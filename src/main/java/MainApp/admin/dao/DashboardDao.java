package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.ActivityLogRow;
import MainApp.admin.model.DashboardStats;
import MainApp.admin.model.UserRow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dashboard counters and recent-activity feeds. */
public final class DashboardDao {

    private DashboardDao() {
    }

    public static DashboardStats stats() throws SQLException {
        String sql = """
                SELECT
                  (SELECT COUNT(*) FROM user_tbl WHERE cleared_at IS NULL),
                  (SELECT COUNT(*) FROM user_tbl
                    WHERE user_status = 'active' AND cleared_at IS NULL),
                  (SELECT COUNT(*) FROM user_tbl
                    WHERE role_id = 2 AND cleared_at IS NULL),
                  (SELECT COUNT(*) FROM content c
                    WHERE c.deleted_at IS NULL),
                  (SELECT COUNT(*) FROM content c
                    WHERE is_active = 1
                      AND c.deleted_at IS NULL),
                  (SELECT COUNT(*) FROM content c
                    WHERE content_type = 'movie' AND c.deleted_at IS NULL),
                  (SELECT COUNT(*) FROM content c
                    WHERE content_type = 'song' AND c.deleted_at IS NULL),
                  (SELECT COUNT(*) FROM game_match),
                  (SELECT COUNT(*) FROM user_report
                    WHERE report_status IN ('pending', 'reviewing')),
                  (SELECT COUNT(*) FROM account_activity_log WHERE event_type = 'login_failed')
                """;
        try (Connection c = DBUtil.getConnection()) {
            AssetAdminDao.ensureDeletedAt(c);
            UserDao.ensureClearedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new DashboardStats(rs.getInt(1), rs.getInt(2), rs.getInt(3),
                            rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7),
                            rs.getInt(8), rs.getInt(9), rs.getInt(10));
                }
            }
        }
        return new DashboardStats(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public static List<ActivityLogRow> recentActivity(int limit) throws SQLException {
        return LogDao.activity("", "All events", limit);
    }

    public static List<UserRow> newestUsers(int limit) throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, r.role_name, u.user_status,
                       u.last_login_at, u.created_at, u.updated_at, a.avatar_file
                  FROM user_tbl u JOIN role r ON r.role_id = u.role_id
                  LEFT JOIN avatar a ON a.avatar_id = u.avatar_id
                 WHERE u.cleared_at IS NULL
                 ORDER BY u.created_at DESC, u.user_id DESC
                 LIMIT ?
                """;
        try (Connection c = DBUtil.getConnection()) {
            UserDao.ensureClearedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, limit);
                List<UserRow> rows = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new UserRow(
                                rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                rs.getString(5), LogDao.text(rs.getTimestamp(6)),
                                LogDao.text(rs.getTimestamp(7)), LogDao.text(rs.getTimestamp(8)),
                                rs.getString(9)));
                    }
                }
                return rows;
            }
        }
    }

    public static List<ActivityLogRow> recentFailedLogins(int limit) throws SQLException {
        return LogDao.activity("", "login_failed", limit);
    }

    /** Unique active player accounts that signed in on each of the last {@code days}. */
    public static Map<LocalDate, Integer> dailyActivePlayers(int days) throws SQLException {
        if (days < 1) {
            throw new IllegalArgumentException("The number of chart days must be positive.");
        }

        LocalDate today = LocalDate.now();
        LocalDate firstDay = today.minusDays(days - 1L);
        Map<LocalDate, Integer> counts = new LinkedHashMap<>();
        for (int day = 0; day < days; day++) {
            counts.put(firstDay.plusDays(day), 0);
        }

        String sql = """
                SELECT DATE(a.created_at), COUNT(DISTINCT a.user_id)
                  FROM account_activity_log a
                  JOIN user_tbl u ON u.user_id = a.user_id
                  JOIN role r ON r.role_id = u.role_id
                 WHERE a.event_type = 'login_success'
                   AND a.created_at >= ?
                   AND a.created_at < ?
                   AND r.role_name = 'player'
                   AND u.user_status = 'active'
                 GROUP BY DATE(a.created_at)
                 ORDER BY DATE(a.created_at)
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setDate(1, java.sql.Date.valueOf(firstDay));
            ps.setDate(2, java.sql.Date.valueOf(today.plusDays(1)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LocalDate date = rs.getDate(1).toLocalDate();
                    if (counts.containsKey(date)) {
                        counts.put(date, rs.getInt(2));
                    }
                }
            }
        }
        return counts;
    }

    /** Top asset categories with their share of non-deleted content records. */
    public static List<String> topCategories(int limit) throws SQLException {
        String sql = """
                SELECT COALESCE(NULLIF(TRIM(c.category), ''), 'Uncategorized') AS category_name,
                       COUNT(*) AS category_count,
                       COUNT(*) * 100.0 / NULLIF(
                           (SELECT COUNT(*) FROM content WHERE deleted_at IS NULL), 0) AS share
                  FROM content c
                 WHERE c.deleted_at IS NULL
                 GROUP BY COALESCE(NULLIF(TRIM(c.category), ''), 'Uncategorized')
                 ORDER BY category_count DESC, category_name
                 LIMIT ?
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, limit));
            List<String> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(String.format(Locale.ROOT, "%s  ·  %.1f%%",
                            rs.getString(1), rs.getDouble(3)));
                }
            }
            return rows;
        }
    }
}
