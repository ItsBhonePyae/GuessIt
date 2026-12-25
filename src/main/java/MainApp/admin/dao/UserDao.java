package MainApp.admin.dao;

import MainApp.util.DBUtil;
import MainApp.admin.model.UserRow;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** All user_tbl operations used by the admin console. Controllers never build SQL. */
public final class UserDao {

    private static volatile boolean clearedAtReady;

    private UserDao() {
    }

    public static List<UserRow> list(String search, String role, String status)
            throws SQLException {
        return list(search, role, status, null, null);
    }

    public static List<UserRow> list(String search, String role, String status,
                                     LocalDate registeredFrom, LocalDate registeredTo)
            throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT u.user_id, u.username, u.email, r.role_name, u.user_status,
                       u.last_login_at, u.created_at, u.updated_at, a.avatar_file
                  FROM user_tbl u
                  JOIN role r ON r.role_id = u.role_id
                  LEFT JOIN avatar a ON a.avatar_id = u.avatar_id
                 WHERE 1 = 1
                """);
        boolean deletedOnly = "deleted".equalsIgnoreCase(status);
        if (deletedOnly) {
            sql.append(" AND u.user_status = 'deleted' AND u.cleared_at IS NULL");
        } else {
            // Removed accounts stay hidden unless the Deleted filter is chosen.
            sql.append(" AND u.user_status <> 'deleted' AND u.cleared_at IS NULL");
        }
        if (has(search)) {
            // Matches the original address too: removed rows keep a
            // "deleted+<id>+" prefix in front of the old e-mail.
            sql.append(" AND (u.username LIKE ? OR u.email LIKE ?)");
        }
        if (has(role) && !"All roles".equals(role)) {
            sql.append(" AND r.role_name = ?");
        }
        if (has(status) && !"All statuses".equals(status) && !deletedOnly) {
            sql.append(" AND u.user_status = ?");
        }
        if (registeredFrom != null) {
            sql.append(" AND u.created_at >= ?");
        }
        if (registeredTo != null) {
            sql.append(" AND u.created_at < ?");
        }
        sql.append(" ORDER BY u.user_id");

        try (Connection c = DBUtil.getConnection()) {
            ensureClearedAt(c);
            try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
                int i = 1;
                if (has(search)) {
                    String like = "%" + search.trim() + "%";
                    ps.setString(i++, like);
                    ps.setString(i++, like);
                }
                if (has(role) && !"All roles".equals(role)) {
                    ps.setString(i++, role);
                }
                if (has(status) && !"All statuses".equals(status) && !deletedOnly) {
                    ps.setString(i++, status);
                }
                if (registeredFrom != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(registeredFrom));
                }
                if (registeredTo != null) {
                    ps.setDate(i++, java.sql.Date.valueOf(registeredTo.plusDays(1)));
                }
                List<UserRow> rows = new ArrayList<>();
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        rows.add(new UserRow(
                                rs.getInt(1), rs.getString(2), displayEmail(rs.getString(3)),
                                rs.getString(4), rs.getString(5), LogDao.text(rs.getTimestamp(6)),
                                LogDao.text(rs.getTimestamp(7)), LogDao.text(rs.getTimestamp(8)),
                                rs.getString(9)));
                    }
                }
                return rows;
            }
        }
    }

    public static List<String> roles() throws SQLException {
        List<String> values = new ArrayList<>();
        values.add("All roles");
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT role_name FROM role ORDER BY role_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                values.add(rs.getString(1));
            }
        }
        return values;
    }

    public static List<String> rolesSafe() {
        try {
            return roles();
        } catch (SQLException e) {
            return List.of("All roles", "player", "admin");
        }
    }

    public static List<String> statuses() {
        return List.of("All statuses", "pending", "active", "suspended", "banned", "deleted");
    }

    /**
     * Removed accounts keep a synthetic {@code deleted+<id>+} prefix on the
     * e-mail so the real address is free for a new sign-up; show the original.
     */
    private static String displayEmail(String email) {
        return originalEmail(email);
    }

    private static final java.util.regex.Pattern DELETED_EMAIL =
            java.util.regex.Pattern.compile("^deleted\\+\\d+\\+(.*)$", java.util.regex.Pattern.DOTALL);

    private static String originalEmail(String stored) {
        if (stored == null) {
            return null;
        }
        java.util.regex.Matcher matcher = DELETED_EMAIL.matcher(stored);
        return matcher.matches() ? matcher.group(1) : stored;
    }

    public static Map<String, Integer> roleCounts() throws SQLException {
        Map<String, Integer> counts = new HashMap<>();
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                     SELECT r.role_name, COUNT(*)
                       FROM user_tbl u
                       JOIN role r ON r.role_id = u.role_id
                      WHERE u.user_status <> 'deleted'
                      GROUP BY r.role_name
                     """);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(rs.getString(1), rs.getInt(2));
            }
        }
        return counts;
    }

    /**
     * Soft-deletes an account: the row stays in user_tbl, the admin list stops
     * showing it, and the e-mail is freed so a new account can use it again.
     */
    public static boolean softDelete(int userId, int adminId, String username,
                                     String email) throws SQLException {
        int changed;
        try (Connection c = DBUtil.getConnection()) {
            c.setAutoCommit(false);
            try {
                String freedEmail = "deleted+" + userId + "+"
                        + (email == null ? "" : email);
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE user_tbl SET user_status = 'deleted', email = ?, "
                                + "locked_until = NULL, failed_login_attempts = 0, "
                                + "updated_at = NOW() "
                                + "WHERE user_id = ? AND user_status <> 'deleted'")) {
                    ps.setString(1, freedEmail);
                    ps.setInt(2, userId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE user_session SET revoked_at = NOW() "
                                    + "WHERE user_id = ? AND revoked_at IS NULL")) {
                        ps.setInt(1, userId);
                        ps.executeUpdate();
                    }
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        // Logged after the delete commits: the activity log references user_tbl,
        // so writing it inside the same transaction deadlocks on the FK lock.
        // Account removal is intentionally not written to account_activity_log.
        if (changed > 0) {
            LogDao.insert(adminId, "user_deleted", "user",
                    "Deleted user #" + userId + " (" + username + ")");
        }
        return changed > 0;
    }

    /**
     * Restores a soft-deleted account: the original e-mail address comes back
     * and the account becomes active again. Refuses when another account is
     * already using that address.
     */
    public static boolean restore(int userId, int adminId, String username) throws SQLException {
        boolean restored;
        try (Connection c = DBUtil.getConnection()) {
            ensureClearedAt(c);
            c.setAutoCommit(false);
            try {
                String storedEmail = null;
                String currentStatus = null;
                boolean cleared = false;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT email, user_status, cleared_at FROM user_tbl "
                                + "WHERE user_id = ? FOR UPDATE")) {
                    ps.setInt(1, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            storedEmail = rs.getString(1);
                            currentStatus = rs.getString(2);
                            cleared = rs.getTimestamp(3) != null;
                        }
                    }
                }
                if (!"deleted".equalsIgnoreCase(currentStatus) || cleared) {
                    c.rollback();
                    return false;
                }
                String original = originalEmail(storedEmail);
                if (has(original)) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT 1 FROM user_tbl WHERE LOWER(email) = LOWER(?) "
                                    + "AND user_id <> ? LIMIT 1")) {
                        ps.setString(1, original);
                        ps.setInt(2, userId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                throw new SQLException("The original e-mail " + original
                                        + " is already used by another account.");
                            }
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE user_tbl SET user_status = 'active', email = ?, "
                                + "locked_until = NULL, failed_login_attempts = 0, "
                                + "updated_at = NOW() "
                                + "WHERE user_id = ? AND user_status = 'deleted' "
                                + "AND cleared_at IS NULL")) {
                    ps.setString(1, original);
                    ps.setInt(2, userId);
                    restored = ps.executeUpdate() > 0;
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        if (restored) {
            // The restore has already committed. Only admin_log records it;
            // restoring is intentionally not written to account_activity_log,
            // and a logging problem must never hide a successful restore.
            try {
                LogDao.insert(adminId, "user_restored", "user",
                        "Restored user #" + userId + " (" + username + ")");
            } catch (SQLException ignored) {
                // Keep the restored account; logging is best effort here.
            }
        }
        return restored;
    }

    public static boolean setStatus(int userId, String status, int adminId, String username)
            throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET user_status = ?, updated_at = NOW() WHERE user_id = ?")) {
            ps.setString(1, status);
            ps.setInt(2, userId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "status_change", "user",
                        "User #" + userId + " (" + username + ") set to " + status);
                String activity = "suspended".equals(status) || "banned".equals(status)
                        || "deleted".equals(status) ? "account_locked" : "account_unlocked";
                LogDao.insertActivity(userId, activity, "Changed by admin #" + adminId);
            }
            return changed > 0;
        }
    }

    public static boolean setRole(int userId, String roleName, int adminId, String username)
            throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET role_id = (SELECT role_id FROM role WHERE role_name = ?), "
                             + "updated_at = NOW() WHERE user_id = ?")) {
            ps.setString(1, roleName);
            ps.setInt(2, userId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "role_change", "user",
                        "User #" + userId + " (" + username + ") role set to " + roleName);
            }
            return changed > 0;
        }
    }

    public static boolean unlock(int userId, int adminId, String username) throws SQLException {
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET failed_login_attempts = 0, locked_until = NULL, "
                             + "user_status = 'active', updated_at = NOW() WHERE user_id = ?")) {
            ps.setInt(1, userId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "account_unlocked", "user",
                        "Unlocked user #" + userId + " (" + username + ")");
                LogDao.insertActivity(userId, "account_unlocked", "Unlocked by admin #" + adminId);
            }
            return changed > 0;
        }
    }

    public static boolean resetPassword(int userId, String newPlain, int adminId, String username)
            throws SQLException {
        String hash = BCrypt.hashpw(newPlain, BCrypt.gensalt(10));
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET password_hash = ?, password_changed_at = NOW(), "
                             + "failed_login_attempts = 0, locked_until = NULL, updated_at = NOW() "
                             + "WHERE user_id = ?")) {
            ps.setString(1, hash);
            ps.setInt(2, userId);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "password_reset", "user",
                        "Password reset for user #" + userId + " (" + username + ")");
                LogDao.insertActivity(userId, "password_changed", "Reset by admin #" + adminId);
            }
            return changed > 0;
        }
    }

    public static boolean create(String username, String email, String plain, String roleName,
                                 int adminId) throws SQLException {
        String hash = BCrypt.hashpw(plain, BCrypt.gensalt(10));
        try (Connection c = DBUtil.getConnection();
             PreparedStatement ps = c.prepareStatement("""
                     INSERT INTO user_tbl
                         (username, email, password_hash, role_id, user_status,
                          email_verified_at, created_at, updated_at)
                     VALUES (?, ?, ?, (SELECT role_id FROM role WHERE role_name = ?),
                             'active', NOW(), NOW(), NOW())
                     """)) {
            ps.setString(1, username);
            ps.setString(2, email);
            ps.setString(3, hash);
            ps.setString(4, roleName);
            int changed = ps.executeUpdate();
            if (changed > 0) {
                LogDao.insert(adminId, "user_created", "user",
                        "Created " + username + " (" + email + ") as " + roleName);
            }
            return changed > 0;
        }
    }

    /**
     * Clears a removed account from the admin console and the system while
     * keeping its database row. The account is already marked deleted and
     * cannot sign in; cleared rows also stop appearing in the Deleted view.
     */
    public static boolean clear(int userId, int adminId, String username) throws SQLException {
        int changed;
        try (Connection c = DBUtil.getConnection()) {
            ensureClearedAt(c);
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE user_tbl SET cleared_at = NOW(), updated_at = NOW() "
                                + "WHERE user_id = ? AND user_status = 'deleted' "
                                + "AND cleared_at IS NULL")) {
                    ps.setInt(1, userId);
                    changed = ps.executeUpdate();
                }
                if (changed > 0) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE user_session SET revoked_at = NOW() "
                                    + "WHERE user_id = ? AND revoked_at IS NULL")) {
                        ps.setInt(1, userId);
                        ps.executeUpdate();
                    }
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        if (changed > 0) {
            LogDao.insert(adminId, "user_cleared", "user",
                    "Cleared removed user #" + userId + " (" + username
                            + ") from the admin console and system");
        }
        return changed > 0;
    }

    /** Adds the cleared_at marker to existing databases on first use. */
    static void ensureClearedAt(Connection c) throws SQLException {
        if (clearedAtReady) {
            return;
        }
        synchronized (UserDao.class) {
            if (clearedAtReady) {
                return;
            }
            boolean exists;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT 1 FROM information_schema.COLUMNS "
                            + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_tbl' "
                            + "AND COLUMN_NAME = 'cleared_at'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    exists = rs.next();
                }
            }
            if (!exists) {
                try (PreparedStatement ps = c.prepareStatement(
                        "ALTER TABLE user_tbl ADD COLUMN cleared_at TIMESTAMP NULL DEFAULT NULL")) {
                    ps.executeUpdate();
                }
            }
            clearedAtReady = true;
        }
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }
}
