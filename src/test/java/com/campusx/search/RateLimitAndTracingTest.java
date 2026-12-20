package com.campusx.search;

import com.campusx.common.TokenBucket;
import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

/** Per-user token bucket (Redis) and trace propagation through the outbox. */
class RateLimitAndTracingTest extends IntegrationTest {

    @Autowired
    TokenBucket bucket;

    @Test
    void tokenBucketAllowsABurstThenRefills() throws Exception {
        String key = "rl:tb:test:" + System.nanoTime();
        for (int i = 0; i < 3; i++) {
            assertThat(bucket.take(key, 3, 2.0).allowed()).isTrue();
        }
        TokenBucket.Result denied = bucket.take(key, 3, 2.0);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterMillis()).isBetween(1L, 500L);   // 2 tokens/s: one token in at most 500 ms
        Thread.sleep(600);
        assertThat(bucket.take(key, 3, 2.0).allowed()).isTrue();
    }

    @Test
    void apiAnswersCarryRateLimitHeaders() throws Exception {
        String token = tokenOfNewUser();
        mockMvc.perform(get("/api/v1/listings").header("Authorization", token))
                .andExpect(header().string("X-RateLimit-Limit", "1000"))
                .andExpect(header().exists("X-RateLimit-Remaining"));
    }

    @org.springframework.boot.test.web.server.LocalServerPort
    int port;

    @Autowired
    com.campusx.outbox.TraceCarrier traces;

    @Autowired
    io.micrometer.tracing.Tracer tracer;

    @Test
    void relaySpanIsAChildOfTheStoredTrace() throws Exception {
        String parent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String[] seen = new String[2];
        traces.runInTrace(parent, "test relay", () -> {
            seen[0] = tracer.currentSpan().context().traceId();
            seen[1] = tracer.currentSpan().context().parentId();
            return null;
        });
        assertThat(seen).containsExactly("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7");
    }

    @Test
    void outboxRowCarriesTheRequestsTraceSoKafkaContinuesIt() throws Exception {
        String token = tokenOfNewUser();
        // A real HTTP call, so the server's observation filter starts a trace for it
        var response = java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(
                        java.net.URI.create("http://localhost:" + port + "/api/v1/listings"))
                .header("Authorization", token).header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(json(Map.of("type", "SALE", "title", "Traced lamp",
                        "description", "Desk lamp", "categoryId", 1, "price", 300)))).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        long id = jsonMapper.readTree(response.body()).get("id").asLong();
        List<String> parents = jdbc.queryForList(
                "SELECT trace_parent FROM outbox_events WHERE topic = 'listing.created' AND msg_key = ?", String.class,
                String.valueOf(id));
        assertThat(parents).hasSize(1);
        // W3C traceparent: version-traceId(32 hex)-parentSpanId(16 hex)-flags
        assertThat(parents.getFirst()).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        // and the relay still publishes it
        await().untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT sent_at IS NOT NULL FROM outbox_events WHERE topic = 'listing.created' AND msg_key = ?",
                Boolean.class, String.valueOf(id))).isTrue());
    }
}
