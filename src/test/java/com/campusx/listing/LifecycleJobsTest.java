package com.campusx.listing;

import com.campusx.matching.MatchingService;
import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Scheduled jobs and email alerts: auto-close, match reminders, 95%+ match emails, the outbox. */
class LifecycleJobsTest extends IntegrationTest {

    @Autowired
    ListingExpiryJob expiryJob;

    @Autowired
    MatchingService matchingService;

    @Test
    void postsOlderThan30DaysAreClosedAndTheOwnerIsTold() throws Exception {
        String owner = tokenOfNewUser();
        long id = create(owner, "FOUND", "Found: grey hoodie " + System.nanoTime(), "Hostel A");
        jdbc.update("UPDATE listings SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(31, ChronoUnit.DAYS)), id);

        assertThat(expiryJob.closeExpired()).isGreaterThanOrEqualTo(1);

        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", owner))
                .andExpect(jsonPath("$.status").value("CLOSED"));
        mockMvc.perform(get("/api/v1/notifications").header("Authorization", owner))
                .andExpect(jsonPath("$.items[0].type").value("LISTING_EXPIRED"));
    }

    @Test
    void ownerCanAskForAMatchUpdateEmail() throws Exception {
        String owner = tokenOfNewUser();
        String email = emailOf(owner);
        long id = create(owner, "LOST", "Lost: purple umbrella " + System.nanoTime(), "Library");

        mockMvc.perform(put("/api/v1/listings/" + id + "/match-reminder").header("Authorization", tokenOfNewUser())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"days\":3}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/listings/" + id + "/match-reminder").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"days\":31}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/listings/" + id + "/match-reminder").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"days\":3}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matchEmailAt").exists());

        // Pretend 3 days passed
        jdbc.update("UPDATE listings SET match_email_at = ? WHERE id = ?", Timestamp.from(Instant.now().minusSeconds(1)), id);
        matchingService.sendDueReminders();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(mail.to(email))
                .anyMatch(m -> m.getSubject().startsWith("Your match update")));
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", owner))
                .andExpect(jsonPath("$.matchEmailAt").doesNotExist());
    }

    @Test
    void nearCertainMatchesAreEmailedUnlessTheUserOptedOut() throws Exception {
        String loser = tokenOfNewUser();
        String finder = tokenOfNewUser();
        String loserEmail = emailOf(loser);
        String finderEmail = emailOf(finder);
        mockMvc.perform(patch("/api/v1/users/me").header("Authorization", finder)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"emailAlerts\":false}"))
                .andExpect(jsonPath("$.emailAlerts").value(false));

        String word = "zx" + System.nanoTime();
        create(loser, "LOST", "Lost " + word + " headphones", "Room 101");
        create(finder, "FOUND", "Found " + word + " headphones", "Room 101");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(mail.to(loserEmail))
                .anyMatch(m -> m.getSubject().startsWith("Very likely match")));
        assertThat(mail.to(finderEmail)).noneMatch(m -> m.getSubject().startsWith("Very likely match"));
        // Every event went through the outbox and was relayed
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(
                jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE sent_at IS NULL", Long.class)).isZero());
    }

    private String emailOf(String token) throws Exception {
        return read(mockMvc.perform(get("/api/v1/users/me").header("Authorization", token)).andReturn())
                .get("email").asString();
    }

    private long create(String token, String kind, String title, String location) throws Exception {
        JsonNode created = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "LOST_FOUND", "kind", kind, "title", title,
                                "description", "Black, over-ear", "categoryId", 1, "locationText", location))))
                .andExpect(status().isCreated()).andReturn());
        return created.get("id").asLong();
    }
}
