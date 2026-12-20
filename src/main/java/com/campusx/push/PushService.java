package com.campusx.push;

import com.campusx.common.ApiException;
import com.campusx.config.AsyncConfig;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Phone/desktop notifications through the browser's push service, so people hear about a match or an offer
 * without email. Each in-app alert is also pushed to every device the user subscribed.
 *
 * Security: the server POSTs to a URL the client gave us, which is a server-side request forgery risk
 * (someone could point it at an internal address). So endpoints must be https on a known push service host.
 * Sending happens on the bounded app executor; a 404/410 answer means the subscription is dead and is deleted.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);

    public record Subscription(Long id, Long userId, String endpoint, String p256dh, String auth) {
    }

    private final JdbcTemplate jdbc;
    private final VapidKeys vapid;
    private final JsonMapper jsonMapper;
    private final Executor executor;
    private final MeterRegistry meters;
    private final Set<String> allowedHostSuffixes;
    private final boolean allowInsecure;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public PushService(JdbcTemplate jdbc, VapidKeys vapid, JsonMapper jsonMapper,
                       @Qualifier(AsyncConfig.APP_EXECUTOR) Executor executor, MeterRegistry meters,
                       @Value("${campusx.push.allowed-hosts:fcm.googleapis.com,push.services.mozilla.com,notify.windows.com,push.apple.com}") Set<String> allowedHostSuffixes,
                       @Value("${campusx.push.allow-insecure-endpoints:false}") boolean allowInsecure) {
        this.jdbc = jdbc;
        this.vapid = vapid;
        this.jsonMapper = jsonMapper;
        this.executor = executor;
        this.meters = meters;
        this.allowedHostSuffixes = allowedHostSuffixes;
        this.allowInsecure = allowInsecure;
    }

    public String publicKey() {
        return vapid.publicKeyBase64();
    }

    public void subscribe(Long userId, String endpoint, String p256dh, String auth) {
        URI uri = checkEndpoint(endpoint);
        try {
            if (WebPushCrypto.unb64(auth).length != 16) {
                throw new IllegalArgumentException("auth must be 16 bytes");
            }
            WebPushCrypto.decodePublic(WebPushCrypto.unb64(p256dh));
        } catch (Exception ex) {
            throw ApiException.badRequest("BAD_PUSH_KEYS", "Subscription keys are not valid");
        }
        // Same endpoint again (re-subscribe, or another account on the same browser): it now belongs to this user.
        jdbc.update("""
                INSERT INTO push_subscriptions (user_id, endpoint, endpoint_hash, p256dh, auth) VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), p256dh = VALUES(p256dh), auth = VALUES(auth)""",
                userId, uri.toString(), sha256(uri.toString()), p256dh, auth);
    }

    public void unsubscribe(Long userId, String endpoint) {
        jdbc.update("DELETE FROM push_subscriptions WHERE endpoint_hash = ? AND user_id = ?", sha256(endpoint), userId);
    }

    public int countFor(Long userId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM push_subscriptions WHERE user_id = ?", Integer.class, userId);
        return n == null ? 0 : n;
    }

    /** Fire and forget: never slows down or fails the caller. */
    public void sendToUser(Long userId, String title, String body, String url) {
        List<Subscription> subs = jdbc.query(
                "SELECT id, user_id, endpoint, p256dh, auth FROM push_subscriptions WHERE user_id = ?",
                (rs, i) -> new Subscription(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                userId);
        if (subs.isEmpty()) {
            return;
        }
        Map<String, String> message = new LinkedHashMap<>();
        message.put("title", title);
        message.put("body", body);
        message.put("url", url);
        byte[] payload = jsonMapper.writeValueAsString(message).getBytes(StandardCharsets.UTF_8);
        for (Subscription sub : subs) {
            executor.execute(() -> send(sub, payload));
        }
    }

    void send(Subscription sub, byte[] payload) {
        try {
            URI uri = URI.create(sub.endpoint());
            String audience = uri.getScheme() + "://" + uri.getAuthority();
            byte[] body = WebPushCrypto.encrypt(payload, WebPushCrypto.unb64(sub.p256dh()), WebPushCrypto.unb64(sub.auth()));
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Encoding", "aes128gcm")
                    .header("Content-Type", "application/octet-stream")
                    .header("TTL", "86400")       // the push service keeps it a day if the phone is offline
                    .header("Urgency", "normal")
                    .header("Authorization", vapid.authorization(audience))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 404 || status == 410) {
                jdbc.update("DELETE FROM push_subscriptions WHERE id = ?", sub.id());
                meters.counter("campusx.push.sent", "result", "expired").increment();
            } else if (status >= 200 && status < 300) {
                meters.counter("campusx.push.sent", "result", "ok").increment();
            } else {
                log.warn("Push to subscription {} failed with HTTP {}: {}", sub.id(), status, response.body());
                meters.counter("campusx.push.sent", "result", "error").increment();
            }
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Push to subscription {} failed: {}", sub.id(), ex.toString());
            meters.counter("campusx.push.sent", "result", "error").increment();
        }
    }

    private URI checkEndpoint(String endpoint) {
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("BAD_PUSH_ENDPOINT", "Not a valid push endpoint");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        boolean https = "https".equals(uri.getScheme());
        boolean knownHost = allowedHostSuffixes.stream().anyMatch(s -> host.equals(s) || host.endsWith("." + s));
        if (!(allowInsecure || (https && knownHost))) {
            throw ApiException.badRequest("BAD_PUSH_ENDPOINT", "Push endpoint must be an https URL of a browser push service");
        }
        return uri;
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
