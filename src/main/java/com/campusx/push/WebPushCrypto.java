package com.campusx.push;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Web Push message encryption (RFC 8291, "aes128gcm" content coding, RFC 8188) with only the JDK.
 *
 * The push service (Google FCM, Mozilla, Apple) relays the message but must not be able to read it, so we
 * encrypt it for the browser:
 *  1. Make a fresh P-256 key pair for this message and do ECDH with the browser's public key (p256dh).
 *  2. Mix that shared secret with the browser's 16-byte auth secret and a random salt using HKDF-SHA256,
 *     giving a 16-byte AES key and a 12-byte nonce.
 *  3. AES-128-GCM encrypt the payload followed by the 0x02 "last record" delimiter.
 * Body = salt (16) | record size (4) | key length (1) | our public key (65) | ciphertext.
 */
public final class WebPushCrypto {

    private static final SecureRandom RANDOM = new SecureRandom();
    static final int RECORD_SIZE = 4096;
    static final ECParameterSpec P256 = p256();

    private WebPushCrypto() {
    }

    public static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret) throws GeneralSecurityException {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        KeyPair as = newKeyPair();
        return encrypt(payload, uaPublic, authSecret, salt, as);
    }

    static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret, byte[] salt, KeyPair as)
            throws GeneralSecurityException {
        byte[] asPublic = encodePublic((ECPublicKey) as.getPublic());
        byte[] ecdh = ecdh((ECPrivateKey) as.getPrivate(), decodePublic(uaPublic));
        byte[][] keyAndNonce = deriveKeyAndNonce(ecdh, authSecret, uaPublic, asPublic, salt);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyAndNonce[0], "AES"), new GCMParameterSpec(128, keyAndNonce[1]));
        byte[] plain = Arrays.copyOf(payload, payload.length + 1);
        plain[payload.length] = 2;   // padding delimiter of the last (only) record
        byte[] cipherText = cipher.doFinal(plain);

        ByteBuffer body = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length + cipherText.length);
        body.put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(cipherText);
        return body.array();
    }

    /** HKDF steps of RFC 8291 section 3.4 and RFC 8188 section 2.2; also used by tests to decrypt. */
    static byte[][] deriveKeyAndNonce(byte[] ecdh, byte[] authSecret, byte[] uaPublic, byte[] asPublic, byte[] salt)
            throws GeneralSecurityException {
        byte[] prkKey = hmac(authSecret, ecdh);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic, new byte[]{1});
        byte[] ikm = hmac(prkKey, keyInfo);
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1})), 12);
        return new byte[][]{cek, nonce};
    }

    public static KeyPair newKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
        return generator.generateKeyPair();
    }

    static byte[] ecdh(ECPrivateKey privateKey, ECPublicKey publicKey) throws GeneralSecurityException {
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(privateKey);
        agreement.doPhase(publicKey, true);
        return agreement.generateSecret();
    }

    /** Uncompressed point: 0x04 | X (32 bytes) | Y (32 bytes). */
    public static byte[] encodePublic(ECPublicKey key) {
        return concat(new byte[]{4}, unsigned32(key.getW().getAffineX()), unsigned32(key.getW().getAffineY()));
    }

    public static ECPublicKey decodePublic(byte[] uncompressed) throws GeneralSecurityException {
        if (uncompressed.length != 65 || uncompressed[0] != 4) {
            throw new GeneralSecurityException("Expected a 65-byte uncompressed P-256 point");
        }
        ECPoint point = new ECPoint(new BigInteger(1, Arrays.copyOfRange(uncompressed, 1, 33)),
                new BigInteger(1, Arrays.copyOfRange(uncompressed, 33, 65)));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, P256));
    }

    public static byte[] encodePrivate(ECPrivateKey key) {
        return unsigned32(key.getS());
    }

    public static ECPrivateKey decodePrivate(byte[] d) throws GeneralSecurityException {
        return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, d), P256));
    }

    public static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static byte[] unb64(String s) {
        return Base64.getUrlDecoder().decode(s.trim().replace('+', '-').replace('/', '_').replace("=", ""));
    }

    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    private static byte[] unsigned32(BigInteger n) {
        byte[] raw = n.toByteArray();
        byte[] out = new byte[32];
        int copy = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - copy, out, 32 - copy, copy);
        return out;
    }

    private static ECParameterSpec p256() {
        try {
            return ((ECPublicKey) newKeyPair().getPublic()).getParams();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("P-256 is not available in this JVM", ex);
        }
    }
}
