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

    /** First EXP that counts toward the given level. Level 1 starts at 0. */
    public static long levelStart(int level) {
        return level <= 1 ? 0L : (long) level * EXP_PER_LEVEL;
    }

    /** Total EXP at which the next level begins. */
    public static long nextLevelTotal(int level) {
        return (long) (Math.max(1, level) + 1) * EXP_PER_LEVEL;
    }

    /** EXP earned inside the current level, clamped to the level span. */
    public static long expIntoLevel(long totalExp, int level) {
        long start = levelStart(level);
        long end = nextLevelTotal(level);
        return Math.max(0L, Math.min(totalExp - start, end - start));
    }

    /** Progress from 0.0 to 1.0 toward the next level. */
    public static double progress(long totalExp, int level) {
        long span = nextLevelTotal(level) - levelStart(level);
        return span <= 0 ? 0 : (double) expIntoLevel(totalExp, level) / span;
    }
}
