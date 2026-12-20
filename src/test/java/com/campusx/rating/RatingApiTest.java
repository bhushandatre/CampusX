package com.campusx.rating;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RatingApiTest extends IntegrationTest {

    private org.springframework.test.web.servlet.ResultActions rate(String token, long listingId, int stars) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listingId + "/rating").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("stars", stars, "comment", "Smooth deal"))));
    }

    @Test
    void onlyTheBuyerRatesOnceAndTheSellersTrustScoreUpdates() throws Exception {
        String seller = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        String stranger = tokenOfNewUser();
        long sellerId = userId(seller);
        long id = createSale(seller, "Study table", 1500);

        rate(buyer, id, 5).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED_TO_RATE"));
        mockMvc.perform(post("/api/v1/listings/" + id + "/claim").header("Authorization", buyer)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated());

        rate(stranger, id, 1).andExpect(status().isForbidden());
        rate(buyer, id, 6).andExpect(status().isBadRequest());
        rate(buyer, id, 4).andExpect(status().isCreated()).andExpect(jsonPath("$.stars").value(4));
        rate(buyer, id, 5).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_RATED"));

        mockMvc.perform(get("/api/v1/users/" + sellerId + "/ratings").header("Authorization", stranger))
                .andExpect(jsonPath("$.average").value(4.0))
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.recent[0].comment").value("Smooth deal"));
        // The post shows the owner's trust score (detail cache was evicted)
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", stranger))
                .andExpect(jsonPath("$.ownerRating").value(4.0))
                .andExpect(jsonPath("$.ownerRatingCount").value(1));
        mockMvc.perform(get("/api/v1/listings/" + id + "/rating").header("Authorization", buyer))
                .andExpect(jsonPath("$.stars").value(4));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(textsOfType(notifications(seller), "NEW_RATING")).containsExactly("You got 4 stars for Study table"));
    }
}
