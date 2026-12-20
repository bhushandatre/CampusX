package com.campusx.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed-window rate limiter: one Redis counter per (subject, window), e.g. rl:ip:10.0.0.7.
 * The first request in a window creates the key with a TTL equal to the window; later requests INCR it.
 *
 * INCR and EXPIRE run inside one Lua script, so they are atomic: two plain commands could leave a key
 * without a TTL (blocked forever) if the app crashed between them.
 *
 * Trade-off: a fixed window allows a burst of up to 2x the limit across a window boundary
 * (100 requests at 0:59 and 100 more at 1:00). A sliding-window log (sorted set of timestamps)
 * or a token bucket smooths this at the cost of more memory/CPU per request.
 *
 * If Redis is down we fall back to an in-memory counter per app instance (fail-soft) instead of
 * rejecting every request or letting everything through unchecked. ConcurrentHashMap is used, not
 * HashMap, because many request threads update it at once; compute() updates one key atomically.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private static final RedisScript<Long> INCR_WITH_TTL = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> localFallback = new ConcurrentHashMap<>();

    public RateLimiter(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** @return true if this call is within the limit, false if it should be rejected with 429. */
    public boolean tryAcquire(String key, int limit, Duration window) {
        try {
            Long count = redis.execute(INCR_WITH_TTL, List.of(key), String.valueOf(window.toSeconds()));
            return count != null && count <= limit;
        } catch (RuntimeException ex) {
            log.warn("Redis unavailable for rate limiting, using local fallback: {}", ex.getMessage());
            return tryAcquireLocally(key, limit, window);
        }
    }

    boolean tryAcquireLocally(String key, int limit, Duration window) {
        long now = clock.millis();
        Window updated = localFallback.compute(key, (k, current) ->
                current == null || now - current.startMillis() >= window.toMillis()
                        ? new Window(now, 1)
                        : new Window(current.startMillis(), current.count() + 1));
        return updated.count() <= limit;
    }

    private record Window(long startMillis, int count) {
    }
}
