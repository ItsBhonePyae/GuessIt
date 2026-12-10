package com.guessit.actualapp.db;

import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** Password hashing / verification helpers shared by the auth test controllers. */
public final class Passwords {

    private static final int BCRYPT_COST = 10;

    private Passwords() {
    }

    /** Creates a salted BCrypt hash ready for {@code user_tbl.password_hash}. */
    public static String hash(String rawPassword) {
        return BCrypt.hashpw(rawPassword, BCrypt.gensalt(BCRYPT_COST));
    }

    /**
     * Verifies a raw password against a stored hash.
     *
     * <p>Supports BCrypt hashes ({@code $2a$/$2b$/$2y$}) as well as the legacy
     * SHA-256 + Base64 hashes written by the original {@code UserDao}, so old
     * rows keep working.</p>
     */
    public static boolean matches(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null || storedHash.isEmpty()) {
            return false;
        }
        if (storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$") || storedHash.startsWith("$2y$")) {
            try {
                return BCrypt.checkpw(rawPassword, storedHash);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return legacySha256(rawPassword).equals(storedHash);
    }

    /** SHA-256 + Base64, the scheme used by the original {@code UserDao}. */
    public static String legacySha256(String rawPassword) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Deterministic SHA-256 digest used for session tokens (high entropy, no salt needed). */
    public static String tokenHash(String token) {
        return legacySha256(token);
    }

    /** True when the stored value is already a BCrypt hash. */
    public static boolean isBcrypt(String storedHash) {
        return storedHash != null
            && (storedHash.startsWith("$2a$") || storedHash.startsWith("$2b$") || storedHash.startsWith("$2y$"));
    }
}
