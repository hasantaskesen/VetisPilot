package com.vetispilot.channel;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-SHA256 signature of a channel request (rule R5).
 *
 * <p>The channel computes {@code HMAC-SHA256(key, timestamp + "." + body)} and sends it as hex in the header
 * {@code X-VP-Signature}, the timestamp (seconds since 1970) in {@code X-VP-Timestamp}. We compute the same with
 * the same key: if one byte of the body, the timestamp or the key is different, the signatures do not match.
 * Like a wax seal: only who has the stamp can make it, and a broken seal shows the letter was opened.</p>
 */
public final class HmacSigner {

    private HmacSigner() { }

    public static String sign(String key, String timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sig = mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sig);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 not available", e);
        }
    }

    /** Compares in constant time, so the answer time does not tell an attacker how many characters were right. */
    public static boolean matches(String key, String timestamp, String body, String signature) {
        if (signature == null || timestamp == null) {
            return false;
        }
        byte[] expected = sign(key, timestamp, body).getBytes(StandardCharsets.UTF_8);
        byte[] given = signature.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, given);
    }
}
