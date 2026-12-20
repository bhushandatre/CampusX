package com.campusx.claim;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClaimApiTest extends IntegrationTest {

    @Test
    void reserveSaleItem_ownListing400_secondClaim409_closed409() throws Exception {
        String owner = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        String late = tokenOfNewUser();
        long id = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "Mattress", "description", "1 year old",
                                "categoryId", 6, "price", 800))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();

        mockMvc.perform(post("/api/v1/listings/" + id + "/claim").header("Authorization", owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OWN_LISTING"));

        mockMvc.perform(post("/api/v1/listings/" + id + "/claim").header("Authorization", buyer))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.listingStatus").value("RESERVED"));

        mockMvc.perform(post("/api/v1/listings/" + id + "/claim").header("Authorization", late))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LISTING_ALREADY_CLAIMED"));

        mockMvc.perform(post("/api/v1/listings/999999999/claim").header("Authorization", late))
                .andExpect(status().isNotFound());

        // Owner and claimant can see who reserved; anyone else has no claim to see
        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimantName").value("Test User"));
        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", buyer))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", late))
                .andExpect(status().isNotFound());
    }
}
