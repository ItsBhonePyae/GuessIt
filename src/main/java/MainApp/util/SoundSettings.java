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
    private static final Preferences PREFS =
            Preferences.userNodeForPackage(SoundSettings.class);

    private SoundSettings() {
    }

    public static boolean isEnabled(int userId) {
        return PREFS.getBoolean(ENABLED + userId, true);
    }

    public static int volume(int userId) {
        return clamp(PREFS.getInt(VOLUME + userId, DEFAULT_VOLUME));
    }

    /** Volume the trailer actually plays at (0 while the sound is off). */
    public static int effectiveVolume(int userId) {
        return isEnabled(userId) ? volume(userId) : 0;
    }

    public static void setEnabled(int userId, boolean enabled) {
        PREFS.putBoolean(ENABLED + userId, enabled);
        flush();
    }

    public static void setVolume(int userId, int value) {
        PREFS.putInt(VOLUME + userId, clamp(value));
        flush();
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
