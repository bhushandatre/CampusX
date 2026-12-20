package com.campusx.savedsearch;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SavedSearchApiTest extends IntegrationTest {

    @Test
    void newPostsMatchingASavedSearchAlertItsOwnerOnce() throws Exception {
        String watcher = tokenOfNewUser();
        String seller = tokenOfNewUser();
        String brand = "zbrand" + System.nanoTime();

        mockMvc.perform(post("/api/v1/saved-searches").header("Authorization", watcher)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EMPTY_SEARCH"));
        long id = read(mockMvc.perform(post("/api/v1/saved-searches").header("Authorization", watcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("q", brand + " cycle", "type", "SALE", "maxPrice", 3000))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
        // Same words again: two searches matching one post must still give ONE alert
        mockMvc.perform(post("/api/v1/saved-searches").header("Authorization", watcher)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("q", brand + " gear")))).andExpect(status().isCreated());

        createSale(seller, "Too expensive " + brand + " cycle", 5000);
        createSale(seller, brand + " bicycle bell", 100);                   // "cycle" is not a prefix of "bicycle"
        long hit = createSale(seller, brand + " cycles, gear model", 2500);  // plural matches; both searches match

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            var texts = textsOfType(notifications(watcher), "SAVED_SEARCH_HIT");
            assertThat(texts).anySatisfy(t -> assertThat(t).contains("cycles, gear model").contains("Rs 2500"));
        });
        Thread.sleep(1500);   // let the other two events be processed too
        var texts = textsOfType(notifications(watcher), "SAVED_SEARCH_HIT");
        assertThat(texts.stream().filter(t -> t.contains(brand)).toList()).hasSize(1);   // one alert, not one per search
        assertThat(texts).noneMatch(t -> t.contains("Too expensive"));
        assertThat(Set.copyOf(texts)).hasSameSizeAs(texts);
        // The seller's own searches never alert the seller
        assertThat(textsOfType(notifications(seller), "SAVED_SEARCH_HIT")).isEmpty();
        assertThat(hit).isPositive();

        mockMvc.perform(get("/api/v1/saved-searches").header("Authorization", watcher))
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(delete("/api/v1/saved-searches/" + id).header("Authorization", seller))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/saved-searches/" + id).header("Authorization", watcher))
                .andExpect(status().isNoContent());
    }
}
