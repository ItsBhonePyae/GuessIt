package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.AdminUser;
import MainApp.admin.model.NotificationItem;
import MainApp.admin.util.AdminSession;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Admin profile updates and database-generated notifications. */
public final class AdminDao {

    private AdminDao() {
    }

    /** Updates the display name only; the account e-mail address is fixed. */
    public static boolean updateProfile(int adminId, String username)
            throws SQLException {
        String sql = "UPDATE user_tbl SET username = ?, updated_at = NOW() "
                + "WHERE user_id = ?";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setInt(2, adminId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "profile_update", "profile",
                        "Profile updated: username=" + username);
            }
            return changed > 0;
        }
    }

    /** Verifies the old password with BCrypt before storing a new BCrypt hash. */
    public static boolean changePassword(int adminId, String oldPlain, String newPlain)
            throws SQLException {
        String current = null;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT password_hash FROM user_tbl WHERE user_id = ?")) {
            ps.setInt(1, adminId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    current = rs.getString(1);
                }
            }
        }
        if (current == null || !BCrypt.checkpw(oldPlain, current)) {
            return false;
        }
        String sql = "UPDATE user_tbl SET password_hash = ?, password_changed_at = NOW(), "
                + "updated_at = NOW() WHERE user_id = ?";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, BCrypt.hashpw(newPlain, BCrypt.gensalt(10)));
            ps.setInt(2, adminId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "password_changed", "profile",
                        "Admin password changed");
            }
            return changed > 0;
        }
    }

    public static AdminUser reload(int adminId) throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, r.role_name, u.user_status
                  FROM user_tbl u JOIN role r ON r.role_id = u.role_id
                 WHERE u.user_id = ?
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, adminId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    AdminUser user = new AdminUser(rs.getInt(1), rs.getString(2),
                            rs.getString(3), rs.getString(4), rs.getString(5));
                    AdminSession.set(user);
                    return user;
                }
            }
        }
        return AdminSession.get();
    }

    /** Notifications are computed from live counters, not hard-coded text. */
    public static List<NotificationItem> notifications() throws SQLException {
        List<NotificationItem> items = new ArrayList<>();
        String time = LogDao.text(Timestamp.valueOf(LocalDateTime.now()));
        try (Connection c = DBUtil.getConnection()) {
            AssetAdminDao.ensureDeletedAt(c);
            UserDao.ensureClearedAt(c);
            int pending = count(c, "SELECT COUNT(*) FROM user_tbl WHERE user_status = 'pending' "
                    + "AND cleared_at IS NULL");
            int locked = count(c, "SELECT COUNT(*) FROM user_tbl "
                    + "WHERE (failed_login_attempts >= 5 OR locked_until > NOW()) "
                    + "AND cleared_at IS NULL");
            int reports = count(c, "SELECT COUNT(*) FROM user_report "
                    + "WHERE report_status IN ('pending', 'reviewing')");
            int inactive = count(c,
                    "SELECT COUNT(*) FROM content WHERE is_active = 0 AND deleted_at IS NULL");
            int twoFactor = count(c, "SELECT COUNT(*) FROM user_tbl "
                    + "WHERE two_factor_enabled = 1 AND cleared_at IS NULL");

            if (pending > 0) {
                items.add(new NotificationItem("Pending accounts",
                        pending + " account(s) are waiting for approval.", time));
            }
            if (locked > 0) {
                items.add(new NotificationItem("Locked accounts",
                        locked + " account(s) are locked after failed logins.", time));
            }
            if (reports > 0) {
                String latest = latestReport(c);
                items.add(new NotificationItem("Open reports",
                        reports + " player report(s) need review"
                                + (latest == null ? "." : " · latest: " + latest), time));
            }
            if (inactive > 0) {
                items.add(new NotificationItem("Inactive assets",
                        inactive + " asset(s) are hidden from the game.", time));
            }
            if (twoFactor > 0) {
                items.add(new NotificationItem("Two-factor users",
                        twoFactor + " account(s) use 2-step verification.", time));
            }
        }
        if (items.isEmpty()) {
            items.add(new NotificationItem("All clear", "No items need attention right now.", time));
        }
        return items;
    }

    private static int count(Connection c, String sql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** Short description of the newest pending report, for the notification text. */
    private static String latestReport(Connection c) throws SQLException {
        String sql = """
                SELECT r.report_type, COALESCE(cl.title, CONCAT('content #', r.content_id))
                  FROM user_report r
                  LEFT JOIN content cl ON cl.content_id = r.content_id
                 WHERE r.report_status IN ('pending', 'reviewing')
                 ORDER BY r.created_at DESC, r.report_id DESC
                 LIMIT 1
                """;
        try (PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String type = ReportDao.typeLabel(rs.getString(1));
                String target = rs.getString(2);
                return target == null ? type : type + " on " + target;
            }
        }
        return null;
    }
}
