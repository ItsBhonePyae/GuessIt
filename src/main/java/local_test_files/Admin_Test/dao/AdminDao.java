package local_test_files.Admin_Test.dao;

import com.guessit.actualapp.util.DBUtil;
import local_test_files.Admin_Test.model.AdminUser;
import local_test_files.Admin_Test.model.NotificationItem;
import local_test_files.Admin_Test.util.AdminSession;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Admin account bootstrap, profile updates and database-generated notifications. */
public final class AdminDao {

    private AdminDao() {
    }

    /** Returns the active admin, creating the demo admin once if the database has none. */
    public static AdminUser resolve() throws SQLException {
        AdminUser admin = findActiveAdmin();
        if (admin != null) {
            return admin;
        }
        ensureAdmin();
        return findActiveAdmin();
    }

    private static AdminUser findActiveAdmin() throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, r.role_name, u.user_status
                  FROM user_tbl u
                  JOIN role r ON r.role_id = u.role_id
                 WHERE u.role_id = 2 AND u.user_status = 'active'
                 ORDER BY u.user_id
                 LIMIT 1
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new AdminUser(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5));
            }
        }
        return null;
    }

    private static void ensureAdmin() throws SQLException {
        String check = "SELECT user_id FROM user_tbl WHERE email = 'admin@guessit.test'";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(check);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String sql = "UPDATE user_tbl SET role_id = 2, user_status = 'active', "
                        + "email_verified_at = NOW(), updated_at = NOW() WHERE user_id = ?";
                try (PreparedStatement up = c.prepareStatement(sql)) {
                    up.setInt(1, rs.getInt(1));
                    up.executeUpdate();
                }
                return;
            }
        }
        String hash = BCrypt.hashpw("admin123", BCrypt.gensalt(10));
        String insert = """
                INSERT INTO user_tbl
                    (email, password_hash, role_id, user_status, email_verified_at,
                     username, created_at, updated_at)
                VALUES ('admin@guessit.test', ?, 2, 'active', NOW(), 'admin', NOW(), NOW())
                """;
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(insert)) {
            ps.setString(1, hash);
            ps.executeUpdate();
        }
    }

    public static boolean updateProfile(int adminId, String username, String email)
            throws SQLException {
        String sql = "UPDATE user_tbl SET username = ?, email = ?, updated_at = NOW() "
                + "WHERE user_id = ?";
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, email);
            ps.setInt(3, adminId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "profile_update", "profile",
                        "Profile updated: username=" + username + ", email=" + email);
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
            int pending = count(c, "SELECT COUNT(*) FROM user_tbl WHERE user_status = 'pending'");
            int locked = count(c, "SELECT COUNT(*) FROM user_tbl "
                    + "WHERE failed_login_attempts >= 5 OR locked_until > NOW()");
            int reports = count(c, "SELECT COUNT(*) FROM user_report WHERE report_status = 'pending'");
            int inactive = count(c, "SELECT COUNT(*) FROM content WHERE is_active = 0");
            int twoFactor = count(c, "SELECT COUNT(*) FROM user_tbl WHERE two_factor_enabled = 1");

            if (pending > 0) {
                items.add(new NotificationItem("Pending accounts",
                        pending + " account(s) are waiting for approval.", time));
            }
            if (locked > 0) {
                items.add(new NotificationItem("Locked accounts",
                        locked + " account(s) are locked after failed logins.", time));
            }
            if (reports > 0) {
                items.add(new NotificationItem("Open reports",
                        reports + " player report(s) need review.", time));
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
}
