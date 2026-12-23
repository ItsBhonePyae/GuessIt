package MainApp.dao;

import MainApp.util.DBUtil;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Daily streak storage. Streaks are recalculated from completed matches in
 * {@code game_match}; logging in by itself never creates a streak day.
 */
public final class StreakDao {

    private StreakDao() {
    }

    /** Snapshot used by the landing widget and the streak detail page. */
    public record StreakData(int currentStreak, int bestStreak, LocalDate startDate,
                             LocalDate lastPlayedDate, Set<LocalDate> playedDates) {
        public boolean playedOn(LocalDate day) {
            return day != null && (day.equals(lastPlayedDate)
                    || (playedDates != null && playedDates.contains(day)));
        }

        public static StreakData empty() {
            return new StreakData(0, 0, null, null, Set.of());
        }
    }

    /** Loads and reconciles the player's streak from their match history. */
    public static StreakData load(int userId) throws SQLException {
        return recalculate(userId);
    }

    /**
     * Marks today as played after a finished match and reconciles the stored
     * streak columns with the full match history.
     */
    public static StreakData recordMatchPlayed(int userId) throws SQLException {
        return recalculate(userId);
    }

    /**
     * Recomputes current streak, best streak, streak start and last played day
     * from every completed match in {@code game_match}, then syncs the streak
     * columns on {@code user_tbl}.
     */
    public static StreakData recalculate(int userId) throws SQLException {
        if (userId <= 0) {
            return StreakData.empty();
        }
        try (Connection c = DBUtil.getConnection()) {
            StreakSchema.ensure(c);
            // Daily streaks belong to player accounts only; admin/other roles
            // keep their stored columns untouched.
            if (!isPlayerAccount(c, userId)) {
                return StreakData.empty();
            }
            Set<LocalDate> played = loadPlayedDates(c, userId);
            LocalDate today = LocalDate.now();

            LocalDate lastDate = null;
            for (LocalDate date : played) {
                if (lastDate == null || date.isAfter(lastDate)) {
                    lastDate = date;
                }
            }

            int current = 0;
            LocalDate startDate = null;
            if (lastDate != null && (lastDate.equals(today)
                    || lastDate.equals(today.minusDays(1)))) {
                current = 1;
                LocalDate cursor = lastDate.minusDays(1);
                while (played.contains(cursor)) {
                    current++;
                    cursor = cursor.minusDays(1);
                }
                startDate = lastDate.minusDays(current - 1L);
            }

            int best = 0;
            int run = 0;
            LocalDate previous = null;
            for (LocalDate date : played) {
                if (previous != null && date.equals(previous.plusDays(1))) {
                    run++;
                } else {
                    run = 1;
                }
                best = Math.max(best, run);
                previous = date;
            }

            syncColumns(c, userId, current, best, startDate, lastDate);
            return new StreakData(current, best, startDate, lastDate, played);
        }
    }

    private static boolean isPlayerAccount(Connection c, int userId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT r.role_name FROM user_tbl u "
                        + "LEFT JOIN role r ON r.role_id = u.role_id "
                        + "WHERE u.user_id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                String role = rs.getString(1);
                return role != null && "player".equalsIgnoreCase(role.trim());
            }
        }
    }

    private static void syncColumns(Connection c, int userId, int current, int best,
                                    LocalDate startDate, LocalDate lastDate)
            throws SQLException {
        int storedCurrent = 0;
        int storedBest = 0;
        LocalDate storedStart = null;
        LocalDate storedLast = null;
        boolean found = false;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COALESCE(daily_streak, 0), COALESCE(daily_best_streak, 0), "
                        + "streak_start_date, streak_last_date "
                        + "FROM user_tbl WHERE user_id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    found = true;
                    storedCurrent = rs.getInt(1);
                    storedBest = rs.getInt(2);
                    Date start = rs.getDate(3);
                    Date last = rs.getDate(4);
                    storedStart = start == null ? null : start.toLocalDate();
                    storedLast = last == null ? null : last.toLocalDate();
                }
            }
        }
        if (!found) {
            return;
        }
        if (storedCurrent == current && storedBest == best
                && java.util.Objects.equals(storedStart, startDate)
                && java.util.Objects.equals(storedLast, lastDate)) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE user_tbl SET daily_streak = ?, daily_best_streak = ?, "
                        + "streak_start_date = ?, streak_last_date = ? "
                        + "WHERE user_id = ?")) {
            ps.setInt(1, current);
            ps.setInt(2, best);
            if (startDate == null) {
                ps.setNull(3, java.sql.Types.DATE);
            } else {
                ps.setDate(3, Date.valueOf(startDate));
            }
            if (lastDate == null) {
                ps.setNull(4, java.sql.Types.DATE);
            } else {
                ps.setDate(4, Date.valueOf(lastDate));
            }
            ps.setInt(5, userId);
            ps.executeUpdate();
        }
    }

    private static Set<LocalDate> loadPlayedDates(Connection c, int userId)
            throws SQLException {
        Set<LocalDate> played = new LinkedHashSet<>();
        String sql = """
                SELECT DISTINCT DATE(ended_at) AS played_date
                  FROM game_match
                 WHERE user_id = ? AND game_status = 'completed'
                   AND ended_at IS NOT NULL
                 ORDER BY played_date
                """;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Date day = rs.getDate(1);
                    if (day != null) {
                        played.add(day.toLocalDate());
                    }
                }
            }
        }
        return played;
    }
}
