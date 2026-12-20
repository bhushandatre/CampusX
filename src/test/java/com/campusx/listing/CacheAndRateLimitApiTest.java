package com.campusx.listing;

import com.campusx.common.RateLimiter;
import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** M5 against a real Redis container: cache fill, eviction on write, both rate limiters. */
class CacheAndRateLimitApiTest extends IntegrationTest {

    @Autowired
    StringRedisTemplate redis;
    @Autowired
    RateLimiter rateLimiter;

    private long createListing(String token, String title) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", title, "description", "d",
                                "categoryId", 1, "price", 10))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void detailIsCachedAndEvictedOnEdit() throws Exception {
        String token = tokenOfNewUser();
        long id = createListing(token, "Headphones");
        String key = "listing:" + id;
        assertThat(redis.hasKey(key)).isFalse();

        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", token)).andExpect(status().isOk());
        assertThat(redis.hasKey(key)).isTrue();
        assertThat(redis.getExpire(key)).isBetween(1L, 600L);

        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 0, "title", "Headphones v2"))))
                .andExpect(status().isOk());
        assertThat(redis.hasKey(key)).isFalse();

        // Next read reloads the new title from MySQL, not a stale copy
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", token))
                .andExpect(jsonPath("$.title").value("Headphones v2"));
    }

    @Test
    void homeFeedIsCachedFor60Seconds() throws Exception {
        String token = tokenOfNewUser();
        mockMvc.perform(get("/api/v1/listings").param("type", "SALE").header("Authorization", token))
                .andExpect(status().isOk());
        assertThat(redis.getExpire("listings:recent:SALE")).isBetween(1L, 60L);

        createListing(token, "Fresh item");   // creating evicts the feed so the new item shows up
        assertThat(redis.hasKey("listings:recent:SALE")).isFalse();
    }

    @Test
    void eleventhListingInAnHourIs429() throws Exception {
        String token = tokenOfNewUser();
        for (int i = 0; i < 10; i++) {
            createListing(token, "Item " + i);
        }
        mockMvc.perform(post("/api/v1/listings").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "One too many", "description", "d",
                                "categoryId", 1, "price", 10))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void redisCounterHasTtlAndBlocksAfterLimit() {
        String key = "rl:test:" + System.nanoTime();
        assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofSeconds(60))).isTrue();
        assertThat(rateLimiter.tryAcquire(key, 3, Duration.ofSeconds(60))).isFalse();
        assertThat(redis.getExpire(key)).isBetween(1L, 60L);
    }
}
