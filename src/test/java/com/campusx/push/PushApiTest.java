package com.campusx.push;

import com.campusx.support.IntegrationTest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plays the browser and the push service: a local HTTP server receives the push, and the test decrypts it
 * with the "browser's" private key, exactly as Chrome or Firefox would (RFC 8291).
 */
class PushApiTest extends IntegrationTest {

    record Received(byte[] body, String authorization, String encoding) {
    }

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void alertsArePushedEncryptedAndSignedAndDeadSubscriptionsAreDropped() throws Exception {
        List<Received> received = new CopyOnWriteArrayList<>();
        AtomicInteger answer = new AtomicInteger(201);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/push/", exchange -> {
            received.add(new Received(exchange.getRequestBody().readAllBytes(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Encoding")));
            exchange.sendResponseHeaders(answer.get(), -1);
            exchange.close();
        });
        server.start();

        String seller = tokenOfNewUser();
        String buyer = tokenOfNewUser();
        JsonNode config = read(mockMvc.perform(get("/api/v1/push/config").header("Authorization", seller)).andReturn());
        String serverKey = config.get("publicKey").asString();

        // The "browser": its own key pair and auth secret
        KeyPair browser = WebPushCrypto.newKeyPair();
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/push/" + System.nanoTime();
        mockMvc.perform(post("/api/v1/push/subscriptions").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("endpoint", endpoint, "keys", Map.of(
                                "p256dh", WebPushCrypto.b64(WebPushCrypto.encodePublic((ECPublicKey) browser.getPublic())),
                                "auth", WebPushCrypto.b64(auth))))))
                .andExpect(status().isNoContent());

        // Any in-app alert is also pushed: here an offer on the seller's item
        long id = createSale(seller, "Kettle", 800);
        mockMvc.perform(post("/api/v1/listings/" + id + "/offers").header("Authorization", buyer)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("amount", 600))))
                .andExpect(status().isCreated());

        await().atMost(Duration.ofSeconds(10)).until(() -> !received.isEmpty());
        Received push = received.getFirst();
        assertThat(push.encoding()).isEqualTo("aes128gcm");

        String json = new String(decrypt(push.body(), (ECPrivateKey) browser.getPrivate(),
                WebPushCrypto.encodePublic((ECPublicKey) browser.getPublic()), auth), StandardCharsets.UTF_8);
        JsonNode message = jsonMapper.readTree(json);
        assertThat(message.get("body").asString()).contains("offered Rs 600 for Kettle");
        assertThat(message.get("url").asString()).isEqualTo("/listings/" + id);

        // VAPID: "vapid t=<JWT>, k=<our public key>", JWT signed with the matching private key
        String[] parts = push.authorization().split(", k=");
        assertThat(parts[1]).isEqualTo(serverKey);
        String jwt = parts[0].substring("vapid t=".length());
        String[] jwtParts = jwt.split("\\.");
        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(WebPushCrypto.decodePublic(WebPushCrypto.unb64(serverKey)));
        verifier.update((jwtParts[0] + "." + jwtParts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verifier.verify(WebPushCrypto.unb64(jwtParts[2]))).isTrue();
        assertThat(new String(WebPushCrypto.unb64(jwtParts[1]))).contains("\"aud\":\"http://127.0.0.1:");

        // The push service says the subscription is gone (410): it is deleted
        answer.set(410);
        mockMvc.perform(post("/api/v1/listings/" + createSale(seller, "Iron", 500) + "/offers")
                .header("Authorization", buyer).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("amount", 400)))).andExpect(status().isCreated());
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM push_subscriptions WHERE endpoint_hash = ?", Integer.class,
                PushService.sha256(endpoint)) == 0);
    }

    @Test
    void onlyHttpsPushServicesAreAccepted() {
        PushService strict = new PushService(null, mock(VapidKeys.class), null, Runnable::run,
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),
                java.util.Set.of("fcm.googleapis.com"), false);
        for (String bad : List.of("http://fcm.googleapis.com/x", "https://169.254.169.254/latest", "https://evil.example/fcm.googleapis.com")) {
            assertThatThrownBy(() -> strict.subscribe(1L, bad, "x", "y"))
                    .hasMessageContaining("https URL of a browser push service");
        }
    }

    /** The browser side of RFC 8291. */
    static byte[] decrypt(byte[] body, ECPrivateKey uaPrivate, byte[] uaPublic, byte[] auth) throws Exception {
        ByteBuffer in = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        in.get(salt);
        assertThat(in.getInt()).isEqualTo(4096);
        byte[] asPublic = new byte[in.get()];
        in.get(asPublic);
        byte[] cipherText = new byte[in.remaining()];
        in.get(cipherText);
        byte[] ecdh = WebPushCrypto.ecdh(uaPrivate, WebPushCrypto.decodePublic(asPublic));
        byte[][] keyAndNonce = WebPushCrypto.deriveKeyAndNonce(ecdh, auth, uaPublic, asPublic, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyAndNonce[0], "AES"), new GCMParameterSpec(128, keyAndNonce[1]));
        byte[] plain = cipher.doFinal(cipherText);
        assertThat(plain[plain.length - 1]).isEqualTo((byte) 2);
        return Arrays.copyOf(plain, plain.length - 1);
    }
}
