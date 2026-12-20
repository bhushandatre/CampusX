package com.campusx.listing;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ListingApiTest extends IntegrationTest {

    private JsonNode createSale(String token, String title) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", title, "description", "Good condition",
                                "categoryId", 2, "price", 250, "locationText", "Hostel B"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.version").value(0))
                .andReturn());
    }

    @Test
    void listingsNeedAuth() throws Exception {
        mockMvc.perform(get("/api/v1/listings")).andExpect(status().isUnauthorized());
    }

    @Test
    void createValidationAndPriceRule() throws Exception {
        String token = tokenOfNewUser();
        mockMvc.perform(post("/api/v1/listings").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "Cycle", "description", "d", "categoryId", 3))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRICE_REQUIRED"));

        Map<String, Object> bad = new HashMap<>();
        bad.put("type", "SALE");
        bad.put("title", "");
        bad.put("categoryId", 3);
        bad.put("price", -5);
        mockMvc.perform(post("/api/v1/listings").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(bad)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.price").exists());
    }

    @Test
    void ownerEditsAndCloses_othersGet403_staleVersionGets409() throws Exception {
        String owner = tokenOfNewUser();
        String other = tokenOfNewUser();
        long id = createSale(owner, "Calculator").get("id").asLong();

        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", other)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 0, "title", "Mine"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LISTING_OWNER"));

        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 0, "price", 199.5))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(199.5))
                .andExpect(jsonPath("$.version").value(1));

        mockMvc.perform(patch("/api/v1/listings/" + id).header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("version", 0, "title", "Old"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        mockMvc.perform(post("/api/v1/listings/" + id + "/close").header("Authorization", other))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/listings/" + id + "/close").header("Authorization", owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void searchAndDetail() throws Exception {
        String token = tokenOfNewUser();
        String word = "zq" + System.nanoTime();
        long id = createSale(token, "Drafter " + word).get("id").asLong();

        mockMvc.perform(get("/api/v1/listings").param("q", word).param("type", "SALE").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].categoryName").value("Books"));

        mockMvc.perform(get("/api/v1/listings").param("size", "51").header("Authorization", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Drafter " + word));
        mockMvc.perform(get("/api/v1/listings/999999999").header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LISTING_NOT_FOUND"));

        mockMvc.perform(get("/api/v1/categories").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));
    }
}
