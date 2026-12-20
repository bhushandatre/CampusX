package com.campusx.listing;

import com.campusx.common.PageResponse;
import com.campusx.listing.dto.ListingResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Cache-aside (lazy loading) in Redis:
 *   read:  look in Redis -> on a miss, load from MySQL and store with a TTL.
 *   write: update MySQL, then DELETE the key (do not update it), so the next read reloads fresh data.
 *
 * Avoiding stale data:
 *  - We evict AFTER the transaction commits. Evicting before commit leaves a gap where another request
 *    reads the old row and puts it back in the cache.
 *  - Every key has a TTL, so even a missed eviction heals itself within 10 minutes (60 s for the feed).
 * Write-through (update the cache on every write) keeps reads always warm but writes data that may never
 * be read and is harder to keep consistent with rollbacks; cache-aside is simpler and the common default.
 *
 * Redis failures never fail a request: reads become misses and writes are skipped.
 */
@Component
public class ListingCache {

    private static final Logger log = LoggerFactory.getLogger(ListingCache.class);
    private static final TypeReference<PageResponse<ListingResponse>> PAGE_TYPE = new TypeReference<>() {
    };

    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final ListingCacheProperties props;

    public ListingCache(StringRedisTemplate redis, JsonMapper jsonMapper, ListingCacheProperties props) {
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.props = props;
    }

    static String listingKey(Long id) {
        return "listing:" + id;
    }

    static String recentKey(ListingType type) {
        return "listings:recent:" + (type == null ? "ALL" : type.name());
    }

    public Optional<ListingResponse> getListing(Long id) {
        return read(listingKey(id)).map(json -> jsonMapper.readValue(json, ListingResponse.class));
    }

    public void putListing(ListingResponse listing) {
        write(listingKey(listing.id()), jsonMapper.writeValueAsString(listing), props.listingTtl());
    }

    public Optional<PageResponse<ListingResponse>> getRecent(ListingType type) {
        return read(recentKey(type)).map(json -> jsonMapper.readValue(json, PAGE_TYPE));
    }

    public void putRecent(ListingType type, PageResponse<ListingResponse> page) {
        write(recentKey(type), jsonMapper.writeValueAsString(page), props.recentFeedTtl());
    }

    /** Drop the detail and every feed key once the current transaction commits. */
    public void evictAfterCommit(Long listingId) {
        Runnable evict = () -> {
            List<String> keys = new java.util.ArrayList<>(List.of(listingKey(listingId), recentKey(null)));
            Arrays.stream(ListingType.values()).map(ListingCache::recentKey).forEach(keys::add);
            delete(keys);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict.run();
                }
            });
        } else {
            evict.run();
        }
    }

    private Optional<String> read(String key) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(key));
        } catch (RuntimeException ex) {
            log.warn("Redis read failed for {}: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    private void write(String key, String value, java.time.Duration ttl) {
        try {
            redis.opsForValue().set(key, value, ttl);
        } catch (RuntimeException ex) {
            log.warn("Redis write failed for {}: {}", key, ex.getMessage());
        }
    }

    private void delete(List<String> keys) {
        try {
            redis.delete(keys);
        } catch (RuntimeException ex) {
            log.warn("Redis delete failed for {}: {}", keys, ex.getMessage());
        }
    }
}
