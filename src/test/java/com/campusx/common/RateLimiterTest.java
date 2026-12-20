package com.campusx.common;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimiterTest {

    /** A clock the test can move forward. */
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2027-01-20T10:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void allowsUpToLimitBasedOnRedisCount() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(10L, 11L);
        RateLimiter limiter = new RateLimiter(redis, Clock.systemUTC());

        assertThat(limiter.tryAcquire("k", 10, Duration.ofHours(1))).isTrue();
        assertThat(limiter.tryAcquire("k", 10, Duration.ofHours(1))).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToLocalWindowWhenRedisIsDown() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RedisConnectionFailureException("down"));
        MutableClock clock = new MutableClock();
        RateLimiter limiter = new RateLimiter(redis, clock);

        assertThat(List.of(
                limiter.tryAcquire("ip", 2, Duration.ofMinutes(1)),
                limiter.tryAcquire("ip", 2, Duration.ofMinutes(1)),
                limiter.tryAcquire("ip", 2, Duration.ofMinutes(1)))).containsExactly(true, true, false);

        clock.now = clock.now.plusSeconds(61);   // next window
        assertThat(limiter.tryAcquire("ip", 2, Duration.ofMinutes(1))).isTrue();
        assertThat(limiter.tryAcquire("other", 2, Duration.ofMinutes(1))).isTrue();
    }
}
