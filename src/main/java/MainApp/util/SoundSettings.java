package MainApp.util;

import java.util.prefs.Preferences;

/**
 * Per-account background trailer sound: on/off plus the manual volume.
 * Stored in the user preferences, like the player theme, so signing in again
 * restores the same values.
 */
public final class SoundSettings {

    public static final int DEFAULT_VOLUME = 80;

    private static final String ENABLED = "sound.enabled.";
    private static final String VOLUME = "sound.volume.";
    /** Last saved values, shared by the sign-in/landing backdrop before login. */
    private static final String GLOBAL_ENABLED = "sound.enabled.current";
    private static final String GLOBAL_VOLUME = "sound.volume.current";
    private static final Preferences PREFS =
            Preferences.userNodeForPackage(SoundSettings.class);

    private SoundSettings() {
    }

    public static boolean isEnabled(int userId) {
        if (userId > 0) {
            return PREFS.getBoolean(ENABLED + userId,
                    PREFS.getBoolean(GLOBAL_ENABLED, true));
        }
        return PREFS.getBoolean(GLOBAL_ENABLED, true);
    }

    public static int volume(int userId) {
        if (userId > 0) {
            return clamp(PREFS.getInt(VOLUME + userId,
                    PREFS.getInt(GLOBAL_VOLUME, DEFAULT_VOLUME)));
        }
        return clamp(PREFS.getInt(GLOBAL_VOLUME, DEFAULT_VOLUME));
    }

    /** Volume the trailer actually plays at (0 while the sound is off). */
    public static int effectiveVolume(int userId) {
        return isEnabled(userId) ? volume(userId) : 0;
    }

    public static void setEnabled(int userId, boolean enabled) {
        PREFS.putBoolean(GLOBAL_ENABLED, enabled);
        if (userId > 0) {
            PREFS.putBoolean(ENABLED + userId, enabled);
        }
        flush();
    }

    public static void setVolume(int userId, int value) {
        int safe = clamp(value);
        PREFS.putInt(GLOBAL_VOLUME, safe);
        if (userId > 0) {
            PREFS.putInt(VOLUME + userId, safe);
        }
        flush();
    }

    /**
     * Mirrors a signed-in account's sound settings to the shared pre-login
     * copy so the sign-in backdrop matches the landing page after logout.
     */
    public static void remember(int userId) {
        if (userId <= 0) {
            return;
        }
        boolean enabled = isEnabled(userId);
        int volume = volume(userId);
        boolean changed = false;
        if (PREFS.getBoolean(GLOBAL_ENABLED, true) != enabled) {
            PREFS.putBoolean(GLOBAL_ENABLED, enabled);
            changed = true;
        }
        if (PREFS.getInt(GLOBAL_VOLUME, DEFAULT_VOLUME) != volume) {
            PREFS.putInt(GLOBAL_VOLUME, volume);
            changed = true;
        }
        if (changed) {
            flush();
        }
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private static void flush() {
        try {
            PREFS.flush();
        } catch (Exception ignored) {
            // The in-memory value still applies for this run.
        }
    }
}
