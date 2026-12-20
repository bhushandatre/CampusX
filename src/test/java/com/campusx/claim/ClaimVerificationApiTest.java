package com.campusx.claim;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Found items: claim requests with a verification answer, decided by the finder. */
class ClaimVerificationApiTest extends IntegrationTest {

    @Test
    void finderSeesAnswersApprovesOneAndTheOthersAreRejected() throws Exception {
        String finder = tokenOfNewUser();
        String realOwner = tokenOfNewUser();
        String guesser = tokenOfNewUser();
        String outsider = tokenOfNewUser();
        long id = createListing(finder, "FOUND", "What name is written on the back?");

        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", outsider))
                .andExpect(jsonPath("$.verificationQuestion").value("What name is written on the back?"));

        claim(guesser, id, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ANSWER_REQUIRED"));
        long guess = read(claim(guesser, id, "No idea, but it is mine").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING")).andReturn()).get("claimId").asLong();
        long real = read(claim(realOwner, id, "  Riya S  ").andExpect(status().isCreated()).andReturn())
                .get("claimId").asLong();
        claim(realOwner, id, "again").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_REQUESTED"));

        // Requests do not take the item: it stays OPEN until the finder decides
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", outsider))
                .andExpect(jsonPath("$.status").value("OPEN"));

        // Only the finder sees the answers
        mockMvc.perform(get("/api/v1/listings/" + id + "/claims").header("Authorization", outsider))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/listings/" + id + "/claims").header("Authorization", finder))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].answer").value("Riya S"));

        // The finder is alerted about each request
        // (filtered: the matcher may add POSSIBLE_MATCH alerts for similar posts from other tests)
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(types(finder))
                .filteredOn("CLAIM_REQUESTED"::equals).hasSize(2));

        mockMvc.perform(post("/api/v1/listings/" + id + "/claims/" + real + "/approve").header("Authorization", outsider))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/listings/" + id + "/claims/" + real + "/approve").header("Authorization", finder))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.listingStatus").value("CLAIMED"));

        // Second approval (e.g. from another tab) loses
        mockMvc.perform(post("/api/v1/listings/" + id + "/claims/" + guess + "/approve").header("Authorization", finder))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", guesser))
                .andExpect(jsonPath("$.status").value("REJECTED"));
        mockMvc.perform(get("/api/v1/listings/" + id + "/claim").header("Authorization", finder))
                .andExpect(jsonPath("$.claimId").value(real));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(types(realOwner)).contains("CLAIM_APPROVED");
            assertThat(types(guesser)).contains("CLAIM_REJECTED");
        });
    }

    @Test
    void rejectLeavesItemOpenAndLostPostsCannotBeClaimed() throws Exception {
        String finder = tokenOfNewUser();
        String other = tokenOfNewUser();
        long found = createListing(finder, "FOUND", null);
        long claimId = read(claim(other, found, null).andExpect(status().isCreated()).andReturn()).get("claimId").asLong();

        mockMvc.perform(post("/api/v1/listings/" + found + "/claims/" + claimId + "/reject").header("Authorization", finder))
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.listingStatus").value("OPEN"));
        mockMvc.perform(post("/api/v1/listings/" + found + "/claims/" + claimId + "/approve").header("Authorization", finder))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLAIM_NOT_PENDING"));
        mockMvc.perform(post("/api/v1/listings/" + found + "/claims/999999/approve").header("Authorization", finder))
                .andExpect(status().isNotFound());

        // Withdraw a pending request, then ask again
        String third = tokenOfNewUser();
        claim(third, found, "mine").andExpect(status().isCreated());
        mockMvc.perform(delete("/api/v1/listings/" + found + "/claim").header("Authorization", third))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(get("/api/v1/listings/" + found + "/claims").header("Authorization", finder))
                .andExpect(jsonPath("$.length()").value(1));
        claim(third, found, "mine, really").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));

        long lost = createListing(finder, "LOST", "ignored for lost posts");
        mockMvc.perform(get("/api/v1/listings/" + lost).header("Authorization", other))
                .andExpect(jsonPath("$.verificationQuestion").doesNotExist());
        claim(other, lost, "hi").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NOT_CLAIMABLE"));
    }

    private long createListing(String token, String kind, String question) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("type", "LOST_FOUND", "kind", kind,
                "title", kind.equals("LOST") ? "Lost: blue umbrella" : "Found: Casio calculator",
                "description", "Room 204", "categoryId", 1));
        if (question != null) {
            body.put("verificationQuestion", question);
        }
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    private ResultActions claim(String token, long listingId, String answer) throws Exception {
        var request = post("/api/v1/listings/" + listingId + "/claim").header("Authorization", token);
        if (answer != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json(Map.of("answer", answer)));
        }
        return mockMvc.perform(request);
    }

    private java.util.List<String> types(String token) throws Exception {
        JsonNode page = read(mockMvc.perform(get("/api/v1/notifications").header("Authorization", token)).andReturn());
        java.util.List<String> out = new java.util.ArrayList<>();
        page.get("items").forEach(n -> out.add(n.get("type").asString()));
        return out;
    }
}
