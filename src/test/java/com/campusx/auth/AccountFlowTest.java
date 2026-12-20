package com.campusx.auth;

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

/** Email verification and password reset, end to end: outbox -> Kafka -> mailer -> link -> API. */
class AccountFlowTest extends IntegrationTest {

    @Test
    void newAccountMustVerifyEmailBeforeLoggingIn() throws Exception {
        String email = uniqueEmail();
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "password123", "name", "Riya"))))
                .andExpect(status().isCreated());

        login(email, "password123").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        String token = awaitToken(email, "/verify");
        JsonNode tokens = read(mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("token", token))))
                .andExpect(status().isOk()).andReturn());
        mockMvc.perform(get("/api/v1/users/me").header("Authorization", "Bearer " + tokens.get("accessToken").asString()))
                .andExpect(jsonPath("$.email").value(email));

        // Links work once
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", token))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LINK"));
        login(email, "password123").andExpect(status().isOk());
    }

    @Test
    void forgotPasswordResetsAndLogsOutEverywhere() throws Exception {
        JsonNode session = registerAndLogin();
        String email = read(mockMvc.perform(get("/api/v1/users/me")
                .header("Authorization", "Bearer " + session.get("accessToken").asString())).andReturn())
                .get("email").asString();

        // Same answer for unknown emails: no account probing
        forgot("nobody-" + System.nanoTime() + "@campus.edu");
        forgot(email);
        String token = awaitToken(email, "/reset-password");

        mockMvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", token, "newPassword", "short"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", token, "newPassword", "brand-new-pass"))))
                .andExpect(status().isNoContent());

        // The old session's refresh token was revoked
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", session.get("refreshToken").asString()))))
                .andExpect(status().isUnauthorized());
        login(email, "password123").andExpect(status().isUnauthorized());
        login(email, "brand-new-pass").andExpect(status().isOk());
    }

    private void forgot(String email) throws Exception {
        mockMvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email))))
                .andExpect(status().isAccepted());
    }

    private String awaitToken(String email, String path) {
        String[] holder = new String[1];
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var token = mail.tokenFromLink(email, path);
            assertThat(token).isPresent();
            holder[0] = token.get();
        });
        return holder[0];
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", password))));
    }
}
