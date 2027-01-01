package MainApp.dao;

import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.OptionalInt;

/**
 * G-Coin wallet, match rewards and the daily login coin claim.
 *
 * <p>Matches award one G-Coin per 1,000 points (daily challenges are handled
 * by the caller and never award coins). The daily login reward depends on the
 * current daily streak: 50 coins per claim for streak days 1-10, then +50 for
 * every further 10 streak days, capped at 500 coins from day 91 onward. The
 * claim resets at 06:00 local time, the same reset as the Daily Challenge.</p>
 */
public final class GCoinDao {

    public static final int POINTS_PER_COIN = 1000;
    public static final int DAILY_BASE_COINS = 50;
    public static final int DAILY_STEP_DAYS = 10;
    public static final int DAILY_STEP_COINS = 50;
    public static final int DAILY_MAX_COINS = 500;

    private static volatile boolean ready;

    private GCoinDao() {
    }

    /** Daily login coin snapshot for the landing page box. */
    public record DailyState(LocalDate claimDay, boolean claimed, int amount,
                             LocalDateTime nextReset) {
        public boolean available() {
            return !claimed;
        }

        /** Whole hours shown in the locked countdown, rounded up. */
        public long hoursUntilReset(LocalDateTime now) {
            long seconds = Duration.between(now, nextReset).getSeconds();
            if (seconds <= 0) {
                return 1;
            }
            return Math.max(1, (seconds + 3599) / 3600);
        }
    }

    /** G-Coins earned from a finished match's points. */
    public static int matchCoins(int points) {
        return Math.max(0, points) / POINTS_PER_COIN;
    }

    /**
     * G-Coins granted by one daily login claim at the given daily streak.
     * 1-10 days: 50, 11-20 days: 100, ... 91+ days: 500 (capped).
     */
    public static int dailyLoginCoins(int streak) {
        int tier = streak <= 1 ? 0 : (streak - 1) / DAILY_STEP_DAYS;
        return Math.min(DAILY_MAX_COINS, DAILY_BASE_COINS + tier * DAILY_STEP_COINS);
    }

    /** Current wallet balance for a player (0 for guests or unknown users). */
    public static int balance(int userId) throws SQLException {
        if (userId <= 0) {
            return 0;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            return balance(c, userId);
        }
    }

    /**
     * Spends G-Coins already stored in the player's wallet. Returns false
     * without changing the wallet when the player cannot afford the amount
     * (guests and unknown users always have a zero balance).
     *
     * <p>Only the stored wallet balance is checked and updated. Match points
     * and any G-Coins a finished match may award later are never touched, so
     * coins earned by an in-progress round cannot pay for a purchase.</p>
     */
    public static boolean spendCoins(int userId, int coins) throws SQLException {
        if (userId <= 0 || coins <= 0) {
            return false;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_stats SET g_coins = g_coins - ? "
                            + "WHERE user_id = ? AND g_coins >= ?")) {
                ps.setInt(1, coins);
                ps.setInt(2, userId);
                ps.setInt(3, coins);
                return ps.executeUpdate() == 1;
            }
        }
    }

    /**
     * Adds the G-Coins earned by a non-daily-challenge match and returns the
     * number of coins added. Scores below 1,000 points add nothing.
     */
    public static int addMatchCoins(int userId, int points) throws SQLException {
        int coins = matchCoins(points);
        if (userId <= 0 || coins <= 0) {
            return 0;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            addCoins(c, userId, coins);
            return coins;
        }
    }

    /** Loads today's daily login reward state for the given streak. */
    public static DailyState dailyState(int userId, int streak) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        LocalDate day = DailyChallengeDao.challengeDay(now);
        int computed = dailyLoginCoins(streak);
        boolean claimed = false;
        int amount = computed;
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            if (userId > 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT amount FROM g_coin_claim "
                                + "WHERE user_id = ? AND claim_day = ?")) {
                    ps.setInt(1, userId);
                    ps.setDate(2, Date.valueOf(day));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            claimed = true;
                            amount = rs.getInt(1);
                        }
                    }
                }
            }
        }
        return new DailyState(day, claimed, amount, DailyChallengeDao.nextReset(now));
    }

    /**
     * Claims today's login coins once. Returns the granted amount, or empty
     * when the claim was already made for this challenge day.
     */
    public static OptionalInt claimDaily(int userId, int streak) throws SQLException {
        if (userId <= 0) {
            return OptionalInt.empty();
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDate day = DailyChallengeDao.challengeDay(now);
        int amount = dailyLoginCoins(streak);
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO g_coin_claim (user_id, claim_day, amount) "
                                + "VALUES (?, ?, ?)")) {
                    ps.setInt(1, userId);
                    ps.setDate(2, Date.valueOf(day));
                    ps.setInt(3, amount);
                    ps.executeUpdate();
                } catch (SQLException duplicate) {
                    if (duplicate.getErrorCode() == 1062) {
                        c.rollback();
                        return OptionalInt.empty();
                    }
                    throw duplicate;
                }
                addCoins(c, userId, amount);
                c.commit();
                return OptionalInt.of(amount);
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static int balance(Connection c, int userId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(g_coins, 0) FROM user_stats WHERE user_id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Math.max(0, rs.getInt(1)) : 0;
            }
        }
    }

    private static void addCoins(Connection c, int userId, int coins) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO user_stats (user_id, g_coins) VALUES (?, ?) "
                        + "ON DUPLICATE KEY UPDATE g_coins = g_coins + VALUES(g_coins)")) {
            ps.setInt(1, userId);
            ps.setInt(2, coins);
            ps.executeUpdate();
        }
    }

    private static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (GCoinDao.class) {
            if (ready) {
                return;
            }
            addCoinColumn(connection);
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS g_coin_claim (
                            user_id INT NOT NULL,
                            claim_day DATE NOT NULL,
                            amount INT NOT NULL,
                            claimed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                            PRIMARY KEY (user_id, claim_day),
                            CONSTRAINT g_coin_claim_ibfk_1
                                FOREIGN KEY (user_id) REFERENCES user_tbl(user_id)
                                ON DELETE CASCADE
                        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                        """);
            }
            ready = true;
        }
    }

    private static void addCoinColumn(Connection connection) throws SQLException {
        try (PreparedStatement check = connection.prepareStatement(
                "SELECT 1 FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_stats' "
                        + "AND COLUMN_NAME = 'g_coins'")) {
            try (ResultSet rs = check.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "ALTER TABLE user_stats ADD COLUMN g_coins INT NOT NULL DEFAULT 0");
        }
    }
}
