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
import java.time.LocalTime;

/**
 * Daily Challenge completion and 6:00 AM reset rules. A challenge becomes
 * unavailable once today's match has been completed and unlocks again at the
 * next 06:00 local time.
 */
public final class DailyChallengeDao {

    public static final LocalTime RESET_TIME = LocalTime.of(6, 0);

    private static volatile boolean ready;

    private DailyChallengeDao() {
    }

    /** Reset/availability snapshot for one player. */
    public record State(LocalDate challengeDay, boolean completed, LocalDateTime nextReset) {
        public boolean available() {
            return !completed;
        }

        /** Whole hours shown in the countdown, rounded up so it never reads 0 while locked. */
        public long hoursUntilReset(LocalDateTime now) {
            long seconds = Duration.between(now, nextReset).getSeconds();
            if (seconds <= 0) {
                return 1;
            }
            return Math.max(1, (seconds + 3599) / 3600);
        }
    }

    /** The challenge day runs from 06:00 to 06:00 instead of midnight to midnight. */
    public static LocalDate challengeDay(LocalDateTime now) {
        return now.toLocalTime().isBefore(RESET_TIME)
                ? now.toLocalDate().minusDays(1)
                : now.toLocalDate();
    }

    public static LocalDate currentChallengeDay() {
        return challengeDay(LocalDateTime.now());
    }

    /** The next 06:00 local reset after the given moment. */
    public static LocalDateTime nextReset(LocalDateTime now) {
        LocalDateTime todayReset = now.toLocalDate().atTime(RESET_TIME);
        return now.isBefore(todayReset) ? todayReset : todayReset.plusDays(1);
    }

    public static State load(int userId) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        LocalDate day = challengeDay(now);
        boolean done = userId > 0 && isCompleted(userId, day);
        return new State(day, done, nextReset(now));
    }

    public static boolean isCompleted(int userId, LocalDate challengeDay) throws SQLException {
        if (userId <= 0 || challengeDay == null) {
            return false;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT 1 FROM daily_challenge_completion "
                            + "WHERE user_id = ? AND challenge_day = ? LIMIT 1")) {
                ps.setInt(1, userId);
                ps.setDate(2, Date.valueOf(challengeDay));
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    public static void markCompleted(int userId, LocalDate challengeDay) throws SQLException {
        if (userId <= 0 || challengeDay == null) {
            return;
        }
        try (Connection c = DBUtil.getConnection()) {
            ensure(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO daily_challenge_completion "
                            + "(user_id, challenge_day, completed_at) VALUES (?, ?, NOW()) "
                            + "ON DUPLICATE KEY UPDATE completed_at = NOW()")) {
                ps.setInt(1, userId);
                ps.setDate(2, Date.valueOf(challengeDay));
                ps.executeUpdate();
            }
        }
    }

    private static void ensure(Connection connection) throws SQLException {
        if (ready) {
            return;
        }
        synchronized (DailyChallengeDao.class) {
            if (ready) {
                return;
            }
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS daily_challenge_completion (
                            user_id INT NOT NULL,
                            challenge_day DATE NOT NULL,
                            completed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                            PRIMARY KEY (user_id, challenge_day),
                            CONSTRAINT daily_challenge_completion_ibfk_1
                                FOREIGN KEY (user_id) REFERENCES user_tbl(user_id)
                                ON DELETE CASCADE
                        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                        """);
            }
            ready = true;
        }
    }
}
