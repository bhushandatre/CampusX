package com.campusx.common;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Token bucket in Redis, shared by every app instance.
 *
 * Each user has a bucket of `capacity` tokens that refills at `refillPerSecond`. A request takes one token;
 * an empty bucket means 429. Unlike the fixed window in RateLimiter, there is no burst at window edges:
 * a user can spend saved-up tokens quickly (opening the app fires several requests at once), but the
 * long-run rate can never exceed the refill rate.
 *
 * The whole read-refill-take-write runs in one Lua script, so it is atomic: two requests of the same user on
 * two instances cannot both take the last token. The time comes from Redis (TIME), not from each app
 * server, so clock differences between instances cannot hand out extra tokens.
 *
 * Memory: one small hash per active user, expiring once the bucket would be full again anyway.
 */
@Component
public class TokenBucket {

    private static final Logger log = LoggerFactory.getLogger(TokenBucket.class);

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final RedisScript<List> TAKE = (RedisScript<List>) (RedisScript) RedisScript.of("""
            local capacity = tonumber(ARGV[1])
            local refill = tonumber(ARGV[2])
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local data = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then
              tokens = capacity
              ts = now
            end
            tokens = math.min(capacity, tokens + math.max(0, now - ts) * refill / 1000)
            local allowed = 0
            local retry = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            else
              retry = math.ceil((1 - tokens) / refill * 1000)
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'ts', now)
            redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / refill * 1000) + 1000)
            return {allowed, math.floor(tokens), retry}
            """, List.class);

    public record Result(boolean allowed, long remaining, long retryAfterMillis) {
    }

    private final StringRedisTemplate redis;
    private final MeterRegistry meters;

    public TokenBucket(StringRedisTemplate redis, MeterRegistry meters) {
        this.redis = redis;
        this.meters = meters;
    }

    public Result take(String key, int capacity, double refillPerSecond) {
        try {
            List<?> out = redis.execute(TAKE, List.of(key), String.valueOf(capacity), String.valueOf(refillPerSecond));
            boolean allowed = ((Number) out.get(0)).longValue() == 1;
            Result result = new Result(allowed, ((Number) out.get(1)).longValue(), ((Number) out.get(2)).longValue());
            if (!allowed) {
                meters.counter("campusx.ratelimit.rejected", "scope", "user").increment();
            }
            return result;
        } catch (RuntimeException ex) {
            // Fail open: a Redis outage must not take the whole API down. The per-IP limit still has a local fallback.
            log.warn("Redis unavailable for the user token bucket, allowing request: {}", ex.getMessage());
            return new Result(true, capacity, 0);
        }
    }
}
