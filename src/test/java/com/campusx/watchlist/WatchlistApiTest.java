package com.campusx.watchlist;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WatchlistApiTest extends IntegrationTest {

    @Test
    void watchersHearAboutPriceDrops() throws Exception {
        String seller = tokenOfNewUser();
        String watcher = tokenOfNewUser();
        long id = createSale(seller, "Guitar", 6000);

        mockMvc.perform(put("/api/v1/listings/" + id + "/watch").header("Authorization", seller))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/listings/" + id + "/watch").header("Authorization", watcher))
                .andExpect(status().isNoContent());
        mockMvc.perform(put("/api/v1/listings/" + id + "/watch").header("Authorization", watcher))
                .andExpect(status().isNoContent());   // saving twice is fine
        mockMvc.perform(get("/api/v1/listings/" + id + "/watch").header("Authorization", watcher))
                .andExpect(jsonPath("$.watching").value(true));

        // A price increase alerts nobody; a drop does
        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 0, "price", 6500))))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 1, "price", 5200))))
                .andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(textsOfType(notifications(watcher), "PRICE_DROP"))
                        .containsExactly("Price drop: Guitar is now Rs 5200 (was Rs 6500)"));
        mockMvc.perform(get("/api/v1/watchlist").header("Authorization", watcher))
                .andExpect(jsonPath("$[0].listing.id").value(id))
                .andExpect(jsonPath("$[0].priceWhenSaved").value(6000.0))
                .andExpect(jsonPath("$[0].priceDropped").value(true));
    }
}
