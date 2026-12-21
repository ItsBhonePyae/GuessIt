package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.ActivityLogRow;
import MainApp.admin.model.AdminLogRow;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Reads the two audit tables and writes admin_log entries. */
public final class LogDao {

    private LogDao() {
    }

    private static final String ACTIVITY_BASE = """
            SELECT a.account_activity_log_id, a.user_id, a.email_attempted, a.event_type,
                   a.failure_reason, a.device_info, a.created_at
              FROM account_activity_log a
             WHERE 1 = 1
            """;

    private static final String ADMIN_BASE = """
            SELECT l.admin_log_id, l.admin_id,
                   COALESCE(u.username, CONCAT('#', l.admin_id)) AS admin_name,
                   l.action, l.entity_type, l.details, l.created_at
              FROM admin_log l
              LEFT JOIN user_tbl u ON u.user_id = l.admin_id
             WHERE 1 = 1
            """;

    public static List<ActivityLogRow> activity(String search, String event, int limit)
            throws SQLException {
        return activity(search, event, limit, 0);
    }

    /** Number of login-activity rows matching the filters. */
    public static int activityCount(String search, String event) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM account_activity_log a WHERE 1 = 1");
        appendActivityFilters(sql, search, event);
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            bindActivityFilters(ps, search, event);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static List<ActivityLogRow> activity(String search, String event, int limit, int offset)
            throws SQLException {
        StringBuilder sql = new StringBuilder(ACTIVITY_BASE);
        appendActivityFilters(sql, search, event);
        sql.append(" ORDER BY a.account_activity_log_id DESC LIMIT ? OFFSET ?");

        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = bindActivityFilters(ps, search, event);
            ps.setInt(i++, limit);
            ps.setInt(i, offset);
            List<ActivityLogRow> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new ActivityLogRow(
                            rs.getLong(1),
                            (Integer) rs.getObject(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            // Read the raw server value: the JDBC timestamp
                            // conversion shifts it when the DB session zone
                            // differs from the JVM zone.
                            rs.getString(7)));
                }
            }
            return rows;
        }
    }

    private static void appendActivityFilters(StringBuilder sql, String search, String event) {
        if (has(search)) {
            sql.append(" AND (a.email_attempted LIKE ? OR a.device_info LIKE ? OR a.failure_reason LIKE ?)");
        }
        if (has(event) && !"All events".equals(event)) {
            sql.append(" AND a.event_type = ?");
        }
    }

    private static int bindActivityFilters(PreparedStatement ps, String search, String event)
            throws SQLException {
        int i = 1;
        if (has(search)) {
            String like = "%" + search.trim() + "%";
            ps.setString(i++, like);
            ps.setString(i++, like);
            ps.setString(i++, like);
        }
        if (has(event) && !"All events".equals(event)) {
            ps.setString(i++, event);
        }
        return i;
    }

    public static List<AdminLogRow> adminActions(String search, String entity, int limit)
            throws SQLException {
        return adminActions(search, entity, limit, 0);
    }

    /** Number of admin-log rows matching the filters. */
    public static int adminActionsCount(String search, String entity) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM admin_log l LEFT JOIN user_tbl u ON u.user_id = l.admin_id "
                        + "WHERE 1 = 1");
        appendAdminFilters(sql, search, entity);
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            bindAdminFilters(ps, search, entity);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static List<AdminLogRow> adminActions(String search, String entity, int limit, int offset)
            throws SQLException {
        StringBuilder sql = new StringBuilder(ADMIN_BASE);
        appendAdminFilters(sql, search, entity);
        sql.append(" ORDER BY l.admin_log_id DESC LIMIT ? OFFSET ?");

        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = bindAdminFilters(ps, search, entity);
            ps.setInt(i++, limit);
            ps.setInt(i, offset);
            List<AdminLogRow> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new AdminLogRow(
                            rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getString(7)));
                }
            }
            return rows;
        }
    }

    private static void appendAdminFilters(StringBuilder sql, String search, String entity) {
        if (has(search)) {
            sql.append(" AND (l.action LIKE ? OR l.details LIKE ? OR u.username LIKE ?)");
        }
        if (has(entity) && !"All entities".equals(entity)) {
            sql.append(" AND l.entity_type = ?");
        }
    }

    private static int bindAdminFilters(PreparedStatement ps, String search, String entity)
            throws SQLException {
        int i = 1;
        if (has(search)) {
            String like = "%" + search.trim() + "%";
            ps.setString(i++, like);
            ps.setString(i++, like);
            ps.setString(i++, like);
        }
        if (has(entity) && !"All entities".equals(entity)) {
            ps.setString(i++, entity);
        }
        return i;
    }

    public static List<String> activityEvents() {
        return List.of("All events", "register", "email_verified", "otp_sent", "otp_verified",
                "otp_failed", "login_success", "login_failed", "logout", "account_locked",
                "account_unlocked", "remember_me_login", "session_revoked",
                "password_reset_requested", "password_changed", "two_factor_enabled",
                "two_factor_disabled", "profile_update");
    }

    public static List<String> adminEntities() {
        return List.of("All entities", "user", "asset", "profile", "session", "report");
    }

    /** Called by every mutating admin action so admin_log always reflects real work. */
    public static void insert(int adminId, String action, String entityType, String details)
            throws SQLException {
        String sql = "INSERT INTO admin_log (admin_id, action, entity_type, details, created_at) "
                + "VALUES (?, ?, ?, ?, NOW())";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, adminId);
            ps.setString(2, action);
            ps.setString(3, entityType);
            ps.setString(4, details);
            ps.executeUpdate();
        }
    }

    /** Writes an account_activity_log row for admin-driven account changes. */
    public static void insertActivity(int userId, String event, String reason)
            throws SQLException {
        String sql = """
                INSERT INTO account_activity_log
                    (user_id, email_attempted, event_type, failure_reason, device_info, created_at)
                VALUES (?, NULL, ?, ?, 'Admin Console', NOW())
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, event);
            ps.setString(3, reason);
            ps.executeUpdate();
        }
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }

    static String text(Timestamp timestamp) {
        return timestamp == null ? "—" : timestamp.toLocalDateTime()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    static Timestamp now() {
        return Timestamp.valueOf(LocalDateTime.now());
    }
}
