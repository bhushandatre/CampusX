package com.campusx;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The spec's integration path across MySQL, Redis, Kafka and DynamoDB:
 * register -> login -> create listing -> claim -> owner's notification arrives (within 5 s, F7).
 */
class EndToEndFlowTest extends IntegrationTest {

    @Test
    void claimNotifiesOwnerWithin5Seconds() throws Exception {
        String owner = tokenOfNewUser();
        String finder = tokenOfNewUser();

        long listingId = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "LOST_FOUND", "title", "Found: Casio calculator",
                                "description", "Left in room 204", "categoryId", 1))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();

        mockMvc.perform(post("/api/v1/listings/" + listingId + "/claim").header("Authorization", finder))
                .andExpect(status().isCreated());

        JsonNode[] holder = new JsonNode[1];
        await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(200)).untilAsserted(() -> {
            JsonNode page = read(mockMvc.perform(get("/api/v1/notifications").header("Authorization", owner))
                    .andExpect(status().isOk()).andReturn());
            assertThat(page.get("items").size()).isEqualTo(1);
            holder[0] = page.get("items").get(0);
        });

        JsonNode notification = holder[0];
        assertThat(notification.get("type").asString()).isEqualTo("LISTING_CLAIMED");
        assertThat(notification.get("listingId").asLong()).isEqualTo(listingId);
        assertThat(notification.get("read").asBoolean()).isFalse();

        String createdAt = notification.get("createdAt").asString();
        mockMvc.perform(post("/api/v1/notifications/" + createdAt + "/read").header("Authorization", owner))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/notifications").header("Authorization", owner))
                .andExpect(jsonPath("$.items[0].read").value(true));

        // Another user cannot mark it: their partition has no such item
        mockMvc.perform(post("/api/v1/notifications/" + createdAt + "/read").header("Authorization", finder))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
    }
}
