package com.campusx.media;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** F3 against LocalStack S3: the bytes go client -> S3 directly, and come back through a signed GET URL. */
class ImageApiTest extends IntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();

    private long createListing(String token) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "SALE", "title", "Camera", "description", "Canon",
                                "categoryId", 1, "price", 9000))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    private JsonNode requestUrl(String token, long listingId, String type, long size, int expectedStatus) throws Exception {
        return read(mockMvc.perform(post("/api/v1/listings/" + listingId + "/images/upload-url")
                        .header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("contentType", type, "contentLength", size))))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    @Test
    void uploadThroughPresignedUrlThenViewIt() throws Exception {
        String owner = tokenOfNewUser();
        long id = createListing(owner);
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3, 4};

        JsonNode upload = requestUrl(owner, id, "image/png", png.length, 200);
        assertThat(upload.get("s3Key").asString()).startsWith("listings/" + id + "/").endsWith(".png");
        assertThat(upload.get("uploadUrl").asString()).contains("X-Amz-Signature");

        HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create(upload.get("uploadUrl").asString()))
                .header("Content-Type", "image/png")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(png)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(put.statusCode()).isEqualTo(200);

        JsonNode detail = read(mockMvc.perform(get("/api/v1/listings/" + id).header("Authorization", owner))
                .andExpect(jsonPath("$.imageUrls.length()").value(1)).andReturn());
        HttpResponse<byte[]> download = http.send(HttpRequest.newBuilder(
                URI.create(detail.get("imageUrls").get(0).asString())).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(png);

        // Search results carry the cover photo for the listing card
        mockMvc.perform(get("/api/v1/listings").param("ownerId", String.valueOf(detail.get("ownerId").asLong()))
                        .header("Authorization", owner))
                .andExpect(jsonPath("$.content[0].imageUrls.length()").value(1));
    }

    @Test
    void enforcesTypeSizeCountAndOwnership() throws Exception {
        String owner = tokenOfNewUser();
        String other = tokenOfNewUser();
        long id = createListing(owner);

        assertThat(requestUrl(owner, id, "image/gif", 100, 400).get("code").asString()).isEqualTo("UNSUPPORTED_IMAGE_TYPE");
        assertThat(requestUrl(owner, id, "image/jpeg", 3_000_000, 400).get("code").asString()).isEqualTo("IMAGE_TOO_LARGE");
        assertThat(requestUrl(other, id, "image/jpeg", 100, 403).get("code").asString()).isEqualTo("NOT_LISTING_OWNER");

        for (int i = 0; i < 3; i++) {
            assertThat(requestUrl(owner, id, "image/jpeg", 100, 200).get("position").asInt()).isEqualTo(i);
        }
        assertThat(requestUrl(owner, id, "image/jpeg", 100, 400).get("code").asString()).isEqualTo("TOO_MANY_IMAGES");
    }
}
