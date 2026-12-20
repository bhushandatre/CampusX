package com.campusx.claim;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F5 proof: 50 different users fire POST /claim at the same listing at the same instant over real HTTP.
 * Exactly one gets 201, the other 49 get 409.
 */
class ClaimConcurrencyTest extends IntegrationTest {

    private static final int USERS = 50;

    @LocalServerPort
    int port;

    @Test
    void fiftyParallelClaimsExactlyOneWins() throws Exception {
        String owner = tokenOfNewUser();
        long listingId = read(mockMvc.perform(post("/api/v1/listings").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("type", "LOST_FOUND", "kind", "FOUND", "title", "Found: black wallet",
                                "description", "Near the canteen", "categoryId", 6))))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();

        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < USERS; i++) {
            tokens.add(tokenOfNewUser());
        }

        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        CountDownLatch ready = new CountDownLatch(USERS);   // every thread is waiting at the gate
        CountDownLatch go = new CountDownLatch(1);          // open the gate for all at once
        List<Future<Integer>> results = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(USERS)) {
            for (String token : tokens) {
                results.add(pool.submit(() -> {
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/api/v1/listings/" + listingId + "/claim"))
                            .header("Authorization", token)
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build();
                    ready.countDown();
                    go.await();
                    return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                }));
            }
            ready.await();
            go.countDown();

            int created = 0;
            int conflicts = 0;
            for (Future<Integer> f : results) {
                int code = f.get();
                if (code == 201) created++;
                else if (code == 409) conflicts++;
            }
            assertThat(created).isEqualTo(1);
            assertThat(conflicts).isEqualTo(USERS - 1);
        }

        mockMvc.perform(get("/api/v1/listings/" + listingId).header("Authorization", owner))
                .andExpect(jsonPath("$.status").value("CLAIMED"))
                .andExpect(jsonPath("$.version").value(1));
    }
}
