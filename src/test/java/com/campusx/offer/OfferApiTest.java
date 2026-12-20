package com.campusx.offer;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OfferApiTest extends IntegrationTest {

    private org.springframework.test.web.servlet.ResultActions offer(String token, long listingId, int amount) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + listingId + "/offers").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("amount", amount, "message", "Cash today"))));
    }

    private long offerId(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return read(r.andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void negotiateCounterAndAcceptReservesForTheBuyer() throws Exception {
        String seller = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        String other = tokenOfNewUser();
        long id = createSale(seller, "Hero cycle", 4000);

        offer(seller, id, 3000).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OWN_LISTING"));
        offer(buyer, id, 4000).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OFFER_NOT_LOWER"));
        long mine = offerId(offer(buyer, id, 3000));
        offer(buyer, id, 3100).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_EXISTS"));
        long theirs = offerId(offer(other, id, 2800));

        // The buyer cannot accept their own offer; the seller counters
        mockMvc.perform(post("/api/v1/offers/" + mine + "/accept").header("Authorization", buyer))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_YOUR_TURN"));
        mockMvc.perform(post("/api/v1/offers/" + mine + "/counter").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("amount", 4500))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COUNTER_TOO_HIGH"));
        mockMvc.perform(post("/api/v1/offers/" + mine + "/counter").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("amount", 3500))))
                .andExpect(jsonPath("$.status").value("COUNTERED"));

        // Seller sees both offers, the other buyer only their own
        mockMvc.perform(get("/api/v1/listings/" + id + "/offers").header("Authorization", seller))
                .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/v1/listings/" + id + "/offers").header("Authorization", other))
                .andExpect(jsonPath("$.length()").value(1));

        // Buyer accepts the counter: item reserved for them, the other offer closed
        mockMvc.perform(post("/api/v1/offers/" + mine + "/accept").header("Authorization", buyer))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.counterAmount").value(3500.0));
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", seller))
                .andExpect(jsonPath("$.status").value("RESERVED"));
        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", seller))
                .andExpect(jsonPath("$.status").value("APPROVED"));
        JsonNode list = read(mockMvc.perform(get("/api/v1/offers/mine").header("Authorization", other)).andReturn());
        assertThat(list.get(0).get("id").asLong()).isEqualTo(theirs);
        assertThat(list.get(0).get("status").asString()).isEqualTo("REJECTED");
        offer(tokenOfNewUser(), id, 2000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LISTING_NOT_AVAILABLE"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(textsOfType(notifications(seller), "OFFER_RECEIVED")).hasSize(2);
            assertThat(textsOfType(notifications(seller), "OFFER_ACCEPTED")).singleElement()
                    .asString().contains("Rs 3500");
            assertThat(textsOfType(notifications(buyer), "OFFER_COUNTERED")).hasSize(1);
            assertThat(textsOfType(notifications(other), "OFFER_REJECTED")).hasSize(1);
        });
    }

    @Test
    void buyerCanWithdrawAndOfferAgain() throws Exception {
        String seller = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        long id = createSale(seller, "Desk lamp", 500);
        long first = offerId(offer(buyer, id, 300));
        mockMvc.perform(delete("/api/v1/offers/" + first).header("Authorization", seller)).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/offers/" + first).header("Authorization", buyer))
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
        offerId(offer(buyer, id, 350));   // a new live offer is allowed once the old one is finished
        mockMvc.perform(post("/api/v1/offers/" + first + "/reject").header("Authorization", seller))
                .andExpect(status().isForbidden());
    }
}
