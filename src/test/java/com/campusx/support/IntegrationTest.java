package com.campusx.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base class for tests that boot the whole app against real containers.
 * All subclasses share one Spring context (same annotations), so containers start once.
 * Helpers register users with unique emails, so tests never depend on each other's data.
 */
// All test traffic comes from 127.0.0.1, so the per-IP limit is raised here; RateLimiterTest covers the logic.
// The per-user bucket is raised too (concurrency tests fire many requests per user); TokenBucketTest covers it.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"campusx.rate-limit.requests-per-minute-per-ip=1000000",
                "campusx.rate-limit.user-burst=1000", "management.tracing.export.enabled=false",
                // PushApiTest delivers to a local http stub; production only allows https push services
                "campusx.push.allow-insecure-endpoints=true"})
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
public abstract class IntegrationTest {

    private static final AtomicInteger USER_SEQ = new AtomicInteger();

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JsonMapper jsonMapper;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected RecordingMailSender mail;

    protected String json(Object body) {
        return jsonMapper.writeValueAsString(body);
    }

    protected JsonNode read(MvcResult result) throws Exception {
        return jsonMapper.readTree(result.getResponse().getContentAsString());
    }

    protected static String uniqueEmail() {
        return "student" + System.nanoTime() + "_" + USER_SEQ.incrementAndGet() + "@campus.edu";
    }

    /** Registers a fresh user and returns their login response (accessToken, refreshToken). */
    protected JsonNode registerAndLogin() throws Exception {
        String email = uniqueEmail();
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "password123", "name", "Test User"))))
                .andExpect(status().isCreated());
        // Skip the emailed link for ordinary tests; AccountFlowTest covers the real verification flow.
        jdbc.update("UPDATE users SET email_verified = TRUE WHERE email = ?", email);
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "password123"))))
                .andExpect(status().isOk())
                .andReturn();
        return read(login);
    }

    protected String tokenOfNewUser() throws Exception {
        return "Bearer " + registerAndLogin().get("accessToken").asString();
    }

    /** POST /listings with the given body; returns the new id. */
    protected long createListing(String token, Map<String, Object> body) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    protected long createSale(String token, String title, int price) throws Exception {
        return createListing(token, Map.of("type", "SALE", "title", title, "description", "Good condition",
                "categoryId", 1, "price", price));
    }

    protected long userId(String token) throws Exception {
        return read(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/v1/users/me").header("Authorization", token)).andReturn()).get("id").asLong();
    }

    /** The user's in-app alerts (newest first). */
    protected JsonNode notifications(String token) throws Exception {
        return read(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/v1/notifications").header("Authorization", token)).andReturn()).get("items");
    }

    protected static java.util.List<String> textsOfType(JsonNode items, String type) {
        java.util.List<String> out = new java.util.ArrayList<>();
        items.forEach(n -> {
            if (type.equals(n.get("type").asString())) {
                out.add(n.get("text").asString());
            }
        });
        return out;
    }
}
