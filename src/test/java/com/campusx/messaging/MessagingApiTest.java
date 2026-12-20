package com.campusx.messaging;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MessagingApiTest extends IntegrationTest {

    /** A real client sends "#" as %23. URI (not String) stops MockMvc from encoding the % a second time. */
    private URI messagesUrl(String conversationId) {
        return URI.create("/api/v1/conversations/" + URLEncoder.encode(conversationId, StandardCharsets.UTF_8) + "/messages");
    }

    @Test
    void buyerAndOwnerChat_outsiderIsForbidden_pagesByCursor() throws Exception {
        JsonNode ownerLogin = registerAndLogin();
        String owner = "Bearer " + ownerLogin.get("accessToken").asString();
        String buyer = tokenOfNewUser();
        String outsider = tokenOfNewUser();
        long buyerId = read(mockMvc.perform(get("/api/v1/users/me").header("Authorization", buyer)).andReturn())
                .get("id").asLong();

        long listingId = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "Guitar", "description", "Yamaha F310",
                                "categoryId", 6, "price", 4000))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();

        String conversationId = read(mockMvc.perform(post("/api/v1/listings/" + listingId + "/messages")
                        .header("Authorization", buyer).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("body", "Is it still available?"))))
                .andExpect(status().isCreated()).andReturn()).get("conversationId").asString();

        // Owner must say whom they reply to
        mockMvc.perform(post("/api/v1/listings/" + listingId + "/messages").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("body", "Yes"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RECIPIENT_REQUIRED"));
        mockMvc.perform(post("/api/v1/listings/" + listingId + "/messages").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("body", "Yes, come to hostel C", "recipientId", buyerId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.conversationId").value(conversationId));

        mockMvc.perform(get("/api/v1/conversations").header("Authorization", owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].conversationId").value(conversationId))
                .andExpect(jsonPath("$[0].otherUserId").value(buyerId))
                .andExpect(jsonPath("$[0].otherUserName").value("Test User"))
                .andExpect(jsonPath("$[0].listingTitle").value("Guitar"))
                .andExpect(jsonPath("$[0].lastMessagePreview").value("Yes, come to hostel C"));

        // Page 1 (newest) then page 2 via cursor
        JsonNode page1 = read(mockMvc.perform(get(URI.create(messagesUrl(conversationId) + "?limit=1"))
                        .header("Authorization", buyer))
                .andExpect(status().isOk()).andReturn());
        assertThat(page1.get("items").get(0).get("body").asString()).isEqualTo("Yes, come to hostel C");
        String cursor = page1.get("nextCursor").asString();

        JsonNode page2 = read(mockMvc.perform(get(URI.create(messagesUrl(conversationId) + "?limit=1&cursor=" + cursor)).header("Authorization", buyer))
                .andExpect(status().isOk()).andReturn());
        assertThat(page2.get("items").get(0).get("body").asString()).isEqualTo("Is it still available?");

        mockMvc.perform(get(messagesUrl(conversationId)).header("Authorization", outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_A_PARTICIPANT"));

        // Owner got a NEW_MESSAGE notification through Kafka
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                mockMvc.perform(get("/api/v1/notifications").header("Authorization", owner))
                        .andExpect(jsonPath("$.items[0].type").value("NEW_MESSAGE")));
    }
}
