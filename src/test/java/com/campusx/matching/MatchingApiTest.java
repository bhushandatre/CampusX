package com.campusx.matching;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Through Kafka: a FOUND post after a matching LOST post alerts both owners and shows up as a match. */
class MatchingApiTest extends IntegrationTest {

    private long postLostFound(String token, String kind, String title, String description, int categoryId, String location)
            throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "LOST_FOUND", "title", title,
                "description", description, "categoryId", categoryId, "locationText", location));
        if (kind != null) body.put("kind", kind);
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void foundPostMatchesEarlierLostPostAndBothOwnersAreAlerted() throws Exception {
        String loser = tokenOfNewUser();
        String finder = tokenOfNewUser();
        String word = "zx" + System.nanoTime();   // unique word keeps this test independent of other data

        long lostId = postLostFound(loser, "LOST", "Lost my " + word + " calculator", "Grey, name on the back", 1, "Room 204");
        long unrelated = postLostFound(finder, "FOUND", "Found red umbrella", "Folding umbrella", 6, "Gym");
        long foundId = postLostFound(finder, "FOUND", "Found " + word + " calculator", "On the last bench", 1, "Room 204");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mockMvc.perform(get("/api/v1/notifications").header("Authorization", loser))
                        .andExpect(jsonPath("$.items[?(@.type == 'POSSIBLE_MATCH')].listingId",
                                org.hamcrest.Matchers.hasItem((int) lostId))));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mockMvc.perform(get("/api/v1/notifications").header("Authorization", finder))
                        .andExpect(jsonPath("$.items[?(@.type == 'POSSIBLE_MATCH')].listingId",
                                org.hamcrest.Matchers.hasItem((int) foundId))));

        JsonNode matches = read(mockMvc.perform(get("/api/v1/listings/" + lostId + "/matches").header("Authorization", loser))
                .andExpect(status().isOk()).andReturn());
        // Other tests share the database, so look for our pair rather than counting every match
        JsonNode ours = null;
        for (JsonNode m : matches) {
            long id = m.get("listing").get("id").asLong();
            assertThat(id).isNotEqualTo(unrelated);
            if (id == foundId) ours = m;
        }
        assertThat(ours).as("found post is among the matches").isNotNull();
        assertThat(ours.get("score").asInt()).isGreaterThanOrEqualTo(MatchScorer.THRESHOLD);
        assertThat(ours.get("reasons").toString()).contains("Same category");

        // The same pair seen from the finder's side; other people cannot look
        mockMvc.perform(get("/api/v1/listings/" + foundId + "/matches").header("Authorization", finder))
                .andExpect(jsonPath("$[*].listing.id", org.hamcrest.Matchers.hasItem((int) lostId)));
        mockMvc.perform(get("/api/v1/listings/" + foundId + "/matches").header("Authorization", loser))
                .andExpect(status().isForbidden());
    }

    @Test
    void lostFoundPostNeedsKindAndCanBeFilteredByIt() throws Exception {
        String token = tokenOfNewUser();
        mockMvc.perform(post("/api/v1/listings").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "LOST_FOUND", "title", "Wallet", "description", "Brown", "categoryId", 6))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("KIND_REQUIRED"));

        String word = "kw" + System.nanoTime();
        postLostFound(token, "LOST", "Lost " + word + " bottle", "Steel", 6, "Gym");
        mockMvc.perform(get("/api/v1/listings").param("q", word).param("kind", "LOST").header("Authorization", token))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].kind").value("LOST"));
        mockMvc.perform(get("/api/v1/listings").param("q", word).param("kind", "FOUND").header("Authorization", token))
                .andExpect(jsonPath("$.totalElements").value(0));
    }
}
