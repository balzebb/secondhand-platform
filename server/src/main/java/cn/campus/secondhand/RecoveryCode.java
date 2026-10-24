package cn.campus.secondhand;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

final class RecoveryCode {
    private static final SecureRandom RANDOM = new SecureRandom();
    private RecoveryCode() {}

    static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static boolean valid(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    static String verifier(String value) {
        if (!valid(value)) throw new IllegalArgumentException("Invalid recovery code format");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    static boolean matches(String code, String stored) {
        if (!valid(code) || stored == null || !stored.matches("[a-f0-9]{64}")) return false;
        return MessageDigest.isEqual(verifier(code).getBytes(StandardCharsets.US_ASCII),
            stored.getBytes(StandardCharsets.US_ASCII));
    }
}
