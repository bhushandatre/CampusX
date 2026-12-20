package com.campusx.push;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.util.List;

/**
 * VAPID (RFC 8292): our server's identity towards push services. The browser subscribes with our public key,
 * and every push carries a short JWT signed with the private key, so nobody else can push to our users.
 *
 * Keys come from VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY if set. Otherwise one pair is generated on first start
 * and stored in app_keys, so it survives restarts and all instances share it (changing it would silently
 * break every existing subscription). INSERT IGNORE + re-read settles a race between two starting instances.
 */
@Component
public class VapidKeys {

    private static final Logger log = LoggerFactory.getLogger(VapidKeys.class);

    private final ECPublicKey publicKey;
    private final ECPrivateKey privateKey;
    private final String subject;
    private final Clock clock;

    public VapidKeys(JdbcTemplate jdbc, Clock clock,
                     @Value("${campusx.push.vapid-public-key:}") String configuredPublic,
                     @Value("${campusx.push.vapid-private-key:}") String configuredPrivate,
                     @Value("${campusx.push.subject:mailto:admin@campus.edu}") String subject) throws GeneralSecurityException {
        this.clock = clock;
        this.subject = subject;
        String pub = configuredPublic;
        String priv = configuredPrivate;
        if (pub.isBlank() || priv.isBlank()) {
            KeyPair fresh = WebPushCrypto.newKeyPair();
            jdbc.update("INSERT IGNORE INTO app_keys (name, value) VALUES ('vapid', ?)",
                    WebPushCrypto.b64(WebPushCrypto.encodePublic((ECPublicKey) fresh.getPublic())) + "."
                            + WebPushCrypto.b64(WebPushCrypto.encodePrivate((ECPrivateKey) fresh.getPrivate())));
            List<String> stored = jdbc.queryForList("SELECT value FROM app_keys WHERE name = 'vapid'", String.class);
            String[] parts = stored.getFirst().split("\\.");
            pub = parts[0];
            priv = parts[1];
            log.info("Using VAPID keys from the database (set VAPID_PUBLIC_KEY/VAPID_PRIVATE_KEY to pin them)");
        }
        this.publicKey = WebPushCrypto.decodePublic(WebPushCrypto.unb64(pub));
        this.privateKey = WebPushCrypto.decodePrivate(WebPushCrypto.unb64(priv));
    }

    public String publicKeyBase64() {
        return WebPushCrypto.b64(WebPushCrypto.encodePublic(publicKey));
    }

    /** Authorization header value for a push to this endpoint origin (e.g. https://fcm.googleapis.com). */
    public String authorization(String audience) throws GeneralSecurityException {
        String header = WebPushCrypto.b64("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        long exp = clock.instant().getEpochSecond() + 12 * 3600;
        String claims = WebPushCrypto.b64(("{\"aud\":\"" + audience + "\",\"exp\":" + exp + ",\"sub\":\"" + subject + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        // P1363 format = raw r|s (64 bytes), which JWT ES256 requires (the default is DER)
        Signature signer = Signature.getInstance("SHA256withECDSAinP1363Format");
        signer.initSign(privateKey);
        signer.update((header + "." + claims).getBytes(StandardCharsets.US_ASCII));
        String jwt = header + "." + claims + "." + WebPushCrypto.b64(signer.sign());
        return "vapid t=" + jwt + ", k=" + publicKeyBase64();
    }
}
