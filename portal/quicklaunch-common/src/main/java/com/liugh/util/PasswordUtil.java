package com.liugh.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Passwords (and the registration codes kept in the same column) as PBKDF2-HMAC-SHA256 hashes, docs/Portal安全与性能改造说明.md
 * S3: "pbkdf2$iterations$salt$hash" (salt 16 bytes, hash 32 bytes, Base64), 83 characters.
 * matches() takes a hash or, for the accounts of before, the plain text; forStorage() hashes only when hashing is on
 * (PasswordColumnConfig turns it on at start when the password columns are wide enough), otherwise keeps the plain text.
 */
public final class PasswordUtil {
    static final String PREFIX = "pbkdf2$";
    static final int ITERATIONS = 120000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile boolean hashing = false;

    private PasswordUtil() {
    }

    public static void setHashing(boolean on) {
        hashing = on;
    }

    public static boolean isHashing() {
        return hashing;
    }

    public static boolean isHashed(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    /** what to write into the password column */
    public static String forStorage(String raw) {
        return raw == null || !hashing ? raw : hash(raw);
    }

    public static String hash(String raw) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return PREFIX + ITERATIONS + "$" + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(pbkdf2(raw, salt, ITERATIONS));
    }

    /** raw against a hash, or against the plain text of an account of before; constant time either way */
    public static boolean matches(String raw, String stored) {
        if (raw == null || stored == null) {
            return false;
        }
        if (!isHashed(stored)) {
            return MessageDigest.isEqual(raw.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
        }
        String[] p = stored.split("\\$");
        if (p.length != 4) {
            return false;
        }
        try {
            byte[] salt = Base64.getDecoder().decode(p[2]);
            byte[] want = Base64.getDecoder().decode(p[3]);
            return MessageDigest.isEqual(want, pbkdf2(raw, salt, Integer.parseInt(p[1])));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] pbkdf2(String raw, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(raw.toCharArray(), salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256", e);
        }
    }
}
