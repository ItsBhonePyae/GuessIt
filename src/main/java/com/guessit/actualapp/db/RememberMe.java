package com.guessit.actualapp.db;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.prefs.Preferences;

/**
 * "Remember ticket" support.
 *
 * <p>Stores the raw session token locally (like a browser cookie) while the
 * database only ever sees its hash inside {@code user_session.token_hash}.</p>
 */
public final class RememberMe {

    private static final Preferences PREFS =
        Preferences.userRoot().node("com/guessit/actualapp/remember");

    private static final String KEY_USER = "userId";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_EXPIRES = "expiresAt";

    private static final SecureRandom RANDOM = new SecureRandom();

    private RememberMe() {
    }

    /** A locally cached token. */
    public static final class Session {
        private final int userId;
        private final String token;
        private final LocalDateTime expiresAt;

        public Session(int userId, String token, LocalDateTime expiresAt) {
            this.userId = userId;
            this.token = token;
            this.expiresAt = expiresAt;
        }

        public int getUserId() {
            return userId;
        }

        public String getToken() {
            return token;
        }

        public LocalDateTime getExpiresAt() {
            return expiresAt;
        }
    }

    /** 32 random bytes, hex encoded. */
    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static void save(int userId, String token, LocalDateTime expiresAt) {
        PREFS.putInt(KEY_USER, userId);
        PREFS.put(KEY_TOKEN, token);
        PREFS.putLong(KEY_EXPIRES, expiresAt.toEpochSecond(ZoneOffset.UTC));
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // Preferences still work in memory for this run.
        }
    }

    /** Stored token, or {@code null} when "remember me" was not used. */
    public static Session load() {
        String token = PREFS.get(KEY_TOKEN, null);
        long expires = PREFS.getLong(KEY_EXPIRES, -1L);
        if (token == null || token.isBlank() || expires < 0) {
            return null;
        }
        LocalDateTime expiresAt =
            LocalDateTime.ofInstant(Instant.ofEpochSecond(expires), ZoneOffset.UTC);
        return new Session(PREFS.getInt(KEY_USER, -1), token, expiresAt);
    }

    public static boolean hasToken() {
        return load() != null;
    }

    /** Removes the cached token (logout, failed validation, "remember" unchecked). */
    public static void clear() {
        PREFS.remove(KEY_USER);
        PREFS.remove(KEY_TOKEN);
        PREFS.remove(KEY_EXPIRES);
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // nothing useful to do
        }
    }
}
