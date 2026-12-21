package MainApp.util;

/**
 * Player level rules: every 10,000 total EXP corresponds to one level.
 * Level 1 covers the first 10,000 EXP (and new accounts before earning any),
 * so 10,000 EXP is Level 1, 20,000 EXP is Level 2, and so on.
 */
public final class Levels {

    public static final int EXP_PER_LEVEL = 10_000;

    private Levels() {
    }

    /** Level for a player's lifetime total EXP. */
    public static int levelFor(long totalExp) {
        return (int) Math.max(1L, totalExp / EXP_PER_LEVEL);
    }
}
