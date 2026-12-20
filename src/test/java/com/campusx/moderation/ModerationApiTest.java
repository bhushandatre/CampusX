package com.campusx.moderation;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ModerationApiTest extends IntegrationTest {

    @Test
    void threeReportsHideAPostAndAModeratorDecides() throws Exception {
        String owner = tokenOfNewUser();
        String title = "Cheap iPhone " + System.nanoTime();
        long id = createSale(owner, title);
        String r1 = tokenOfNewUser();

        report(owner, id).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OWN_LISTING"));
        report(r1, id).andExpect(status().isCreated());
        report(r1, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_REPORTED"));
        report(tokenOfNewUser(), id).andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", r1)).andExpect(status().isOk());
        report(tokenOfNewUser(), id).andExpect(status().isCreated());

        // Hidden after the third report: gone from search and detail, still visible to its owner
        mockMvc.perform(get("/api/v1/listings").param("q", title).header("Authorization", r1))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", r1)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", owner))
                .andExpect(jsonPath("$.hidden").value(true));

        mockMvc.perform(get("/api/v1/admin/reports").header("Authorization", r1)).andExpect(status().isForbidden());
        String admin = adminToken();
        mockMvc.perform(get("/api/v1/admin/reports").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.listingId == " + id + ")].reports.length()").value(3));

        moderate(admin, id, "DISMISS");
        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", r1))
                .andExpect(jsonPath("$.hidden").value(false));

        // Every decision lands in the audit log, readable by admins only
        mockMvc.perform(get("/api/v1/admin/audit").header("Authorization", r1)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/audit").header("Authorization", admin))
                .andExpect(jsonPath("$[?(@.targetId == " + id + " && @.action == 'DISMISS_REPORTS')].details")
                        .value(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("3 open report(s)"))))
                .andExpect(jsonPath("$[?(@.targetId == " + id + ")].adminName").value(org.hamcrest.Matchers.hasItem("Mod")));
    }

    @Test
    void banningTheOwnerRemovesThePostAndBlocksLogin() throws Exception {
        JsonNode session = registerAndLogin();
        String owner = "Bearer " + session.get("accessToken").asString();
        String email = read(mockMvc.perform(get("/api/v1/users/me").header("Authorization", owner)).andReturn())
                .get("email").asString();
        long id = createSale(owner, "Exam answers for sale");
        report(tokenOfNewUser(), id).andExpect(status().isCreated());

        String admin = adminToken();
        moderate(admin, id, "BAN_OWNER");
        long ownerId = read(mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", admin)).andReturn())
                .get("ownerId").asLong();
        mockMvc.perform(get("/api/v1/admin/audit").header("Authorization", admin))
                .andExpect(jsonPath("$[?(@.targetType == 'USER' && @.targetId == " + ownerId + ")].action")
                        .value(org.hamcrest.Matchers.hasItem("BAN_USER")))
                .andExpect(jsonPath("$[?(@.targetType == 'LISTING' && @.targetId == " + id + ")].action")
                        .value(org.hamcrest.Matchers.hasItem("REMOVE_LISTING")));

        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", owner))
                .andExpect(jsonPath("$.status").value("CLOSED"));
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "password123"))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"));
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("refreshToken", session.get("refreshToken").asString()))))
                .andExpect(status().isUnauthorized());
    }

    private String adminToken() throws Exception {
        String email = uniqueEmail();
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", "password123", "name", "Mod"))));
        jdbc.update("UPDATE users SET email_verified = TRUE, role = 'ADMIN' WHERE email = ?", email);
        return "Bearer " + read(mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", "password123")))).andReturn())
                .get("accessToken").asString();
    }

    private long createSale(String token, String title) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", title, "description", "Too good to be true",
                                "categoryId", 1, "price", 999))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions report(String token, long id) throws Exception {
        return mockMvc.perform(post("/api/v1/listings/" + id + "/report").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("reason", "SCAM", "details", "fake"))));
    }

    private void moderate(String admin, long id, String action) throws Exception {
        mockMvc.perform(post("/api/v1/admin/listings/" + id + "/moderate").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("action", action))))
                .andExpect(status().isNoContent());
    }
}
