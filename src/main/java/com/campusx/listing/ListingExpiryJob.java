package com.campusx.listing;

import com.campusx.notification.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Nightly: closes posts that stayed OPEN longer than campusx.listings.expire-after (30 days), so the feed
 * does not fill up with stale items, and tells the owner. Runs on one instance (ShedLock), in batches of 200,
 * each batch in its own short transaction so a big backlog never holds locks for long.
 */
@Component
public class ListingExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(ListingExpiryJob.class);
    private static final int BATCH = 200;

    private final ListingRepository listings;
    private final ListingCache cache;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration expireAfter;

    public ListingExpiryJob(ListingRepository listings, ListingCache cache, NotificationService notifications,
                            TransactionTemplate tx, Clock clock,
                            @Value("${campusx.listings.expire-after:30d}") Duration expireAfter) {
        this.listings = listings;
        this.cache = cache;
        this.notifications = notifications;
        this.tx = tx;
        this.clock = clock;
        this.expireAfter = expireAfter;
    }

    @Scheduled(cron = "${campusx.listings.expiry-cron:0 30 3 * * *}", zone = "Asia/Kolkata")
    @SchedulerLock(name = "closeExpiredListings", lockAtMostFor = "30m")
    public void scheduledRun() {
        closeExpired();
    }

    /** Public for tests and manual runs; the schedule goes through scheduledRun() and its lock. */
    public int closeExpired() {
        Instant cutoff = clock.instant().minus(expireAfter);
        int total = 0;
        List<Long> ids;
        do {
            ids = listings.findOpenCreatedBefore(cutoff, PageRequest.of(0, BATCH));
            List<Long> batch = ids;
            tx.executeWithoutResult(status -> batch.forEach(this::expire));
            total += ids.size();
        } while (ids.size() == BATCH);
        if (total > 0) {
            log.info("Closed {} listings older than {}", total, expireAfter);
        }
        return total;
    }

    private void expire(Long id) {
        listings.findWithDetailsById(id).ifPresent(l -> {
            if (l.getStatus() != ListingStatus.OPEN) {
                return;
            }
            l.close();
            l.setMatchEmailAt(null);
            cache.evictAfterCommit(id);
            notifications.onListingExpired(l.getOwner().getId(), id, l.getTitle(), clock.instant());
        });
    }
}
