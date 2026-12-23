package MainApp.dao;

import MainApp.model.User;
import MainApp.util.Db;
import MainApp.util.Levels;
import MainApp.util.PasswordPolicy;
import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.sql.Statement;
import java.util.Base64;

/** Database access for password auth, account verification, and device sessions. */
public final class AuthDao {
    private static final String TOKEN_KEY = "MainApp.rememberMeToken";
    private static final java.util.prefs.Preferences PREFS =
            java.util.prefs.Preferences.userNodeForPackage(AuthDao.class);
    private static final int MAX_LOGIN_ATTEMPTS = 5;

    private AuthDao() {
    }

    /**
     * Checks credentials and records lockout attempts. Pending accounts are
     * returned to the caller so their email can be verified before activation.
     */
    public static User login(String identifier, String password) throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, u.user_status, r.role_name,
                       COALESCE(st.user_level, 1), COALESCE(st.total_exp, 0),
                       u.password_hash, COALESCE(u.two_factor_enabled, 0),
                       COALESCE(u.failed_login_attempts, 0),
                       COALESCE(u.locked_until > NOW(), 0)
                  FROM user_tbl u
                  LEFT JOIN role r ON r.role_id = u.role_id
                  LEFT JOIN user_stats st ON st.user_id = u.user_id
                 WHERE u.email = ? OR u.username = ?
                 ORDER BY (u.email = ?) DESC
                 LIMIT 1
                 FOR UPDATE
                """;
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, identifier);
                ps.setString(2, identifier);
                ps.setString(3, identifier);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        c.commit();
                        activityAttempt(identifier, "Unknown account");
                        return null;
                    }

                    int userId = rs.getInt(1);
                    String status = rs.getString(4);
                    if (rs.getBoolean(11)) {
                        c.commit();
                        activity(userId, "login_failed", null, "Account locked after too many failed attempts");
                        throw new SQLTransientException(
                                "Too many failed attempts. Try again in 15 minutes.");
                    }
                    if ("deleted".equals(status)) {
                        c.commit();
                        activity(userId, "login_failed", null, "Account has been removed");
                        throw new SQLException("This account has been removed.");
                    }
                    if (!"active".equals(status) && !"pending".equals(status)) {
                        c.commit();
                        activity(userId, "login_failed", null, "Account is " + status);
                        throw new SQLException("This account is not available for sign-in.");
                    }

                    String hash = rs.getString(8);
                    if (hash == null || password == null || !BCrypt.checkpw(password, hash)) {
                        int failures = rs.getInt(10) + 1;
                        boolean lock = failures >= MAX_LOGIN_ATTEMPTS;
                        try (PreparedStatement update = c.prepareStatement(
                                "UPDATE user_tbl SET failed_login_attempts = ?, "
                                        + "locked_until = CASE WHEN ? THEN "
                                        + "DATE_ADD(NOW(), INTERVAL 15 MINUTE) ELSE NULL END "
                                        + "WHERE user_id = ?")) {
                            update.setInt(1, lock ? 0 : failures);
                            update.setBoolean(2, lock);
                            update.setInt(3, userId);
                            update.executeUpdate();
                        }
                        c.commit();
                        activity(userId, "login_failed", null, lock
                                ? "Too many failed attempts - account locked for 15 minutes"
                                : "Wrong password");
                        if (lock) {
                            throw new SQLTransientException(
                                    "Too many failed attempts. Try again in 15 minutes.");
                        }
                        return null;
                    }

                    try (PreparedStatement update = c.prepareStatement(
                            "UPDATE user_tbl SET failed_login_attempts = 0, "
                                    + "locked_until = NULL WHERE user_id = ?")) {
                        update.setInt(1, userId);
                        update.executeUpdate();
                    }
                    User user = new User(userId, rs.getString(2), rs.getString(3),
                            status, rs.getString(5), Levels.levelFor(rs.getInt(7)), rs.getInt(7),
                            rs.getBoolean(9));
                    c.commit();
                    return user;
                }
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    /** Creates an unverified pending account; email OTP activation is separate. */
    public static User register(String username, String email, String password)
            throws SQLException {
        if (username == null || !username.matches("[A-Za-z0-9._-]{3,32}")
                || email == null || !email.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
                || !PasswordPolicy.isValid(password)) {
            throw new IllegalArgumentException("Account details do not meet the requirements.");
        }
        email = email.trim().toLowerCase(java.util.Locale.ROOT);
        String sql = """
                INSERT INTO user_tbl
                    (username, email, password_hash, role_id, user_status,
                     email_verified_at, created_at, updated_at)
                VALUES (?, ?, ?, 1, 'pending', NULL, NOW(), NOW())
                """;
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, username);
                ps.setString(2, email);
                ps.setString(3, BCrypt.hashpw(password, BCrypt.gensalt(12)));
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("Could not create the account.");
                    }
                    int id = keys.getInt(1);
                    activity(c, id, "register", null, email, null);
                    c.commit();
                    return new User(id, username, email, "pending",
                            "player", 1, 0, false);
                }
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static boolean isEmailTaken(String email) throws SQLException {
        return Db.count("SELECT COUNT(*) FROM user_tbl "
                + "WHERE email = ? AND user_status <> 'deleted'", email) > 0;
    }

    public static boolean isUsernameTaken(String username) throws SQLException {
        return Db.count("SELECT COUNT(*) FROM user_tbl WHERE username = ?", username) > 0;
    }

    public static User activeAccount(String email) throws SQLException {
        String sql = """
                SELECT u.user_id, u.username, u.email, u.user_status, r.role_name,
                       COALESCE(st.user_level, 1), COALESCE(st.total_exp, 0),
                       COALESCE(u.two_factor_enabled, 0)
                  FROM user_tbl u
                  LEFT JOIN role r ON r.role_id = u.role_id
                  LEFT JOIN user_stats st ON st.user_id = u.user_id
                 WHERE u.email = ? AND u.user_status = 'active'
                """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? userFrom(rs, true) : null;
            }
        }
    }

    /**
     * Maps a Google identity only after its provider reports a verified email.
     * The app's email is the stable link key; Google itself is not granted a
     * password or a remember-me session by this method.
     */
    public static User googleAccount(String email, String displayName) throws SQLException {
        String normalizedEmail = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalizedEmail.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            throw new SQLException("Google did not return a valid email address.");
        }

        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement find = c.prepareStatement("""
                    SELECT u.user_id, u.username, u.email, u.user_status, r.role_name,
                           COALESCE(st.user_level, 1), COALESCE(st.total_exp, 0),
                           COALESCE(u.two_factor_enabled, 0)
                      FROM user_tbl u
                      LEFT JOIN role r ON r.role_id = u.role_id
                      LEFT JOIN user_stats st ON st.user_id = u.user_id
                     WHERE u.email = ?
                     FOR UPDATE
                    """)) {
                find.setString(1, normalizedEmail);
                try (ResultSet rs = find.executeQuery()) {
                    if (rs.next()) {
                        String status = rs.getString(4);
                        if (!"active".equals(status) && !"pending".equals(status)) {
                            throw new SQLException("This account is not available for sign-in.");
                        }
                        int id = rs.getInt(1);
                        if ("pending".equals(status)) {
                            try (PreparedStatement activate = c.prepareStatement(
                                    "UPDATE user_tbl SET user_status = 'active', "
                                            + "email_verified_at = NOW(), updated_at = NOW() "
                                            + "WHERE user_id = ?")) {
                                activate.setInt(1, id);
                                activate.executeUpdate();
                            }
                            activity(c, id, "email_verified", null, normalizedEmail, null);
                        }
                        User user = new User(id, rs.getString(2), rs.getString(3),
                                "active", rs.getString(5), Levels.levelFor(rs.getInt(7)), rs.getInt(7),
                                rs.getBoolean(8));
                        c.commit();
                        return user;
                    }
                }

                String username = uniqueGoogleUsername(c, displayName);
                byte[] secret = new byte[32];
                new SecureRandom().nextBytes(secret);
                String randomPassword = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
                try (PreparedStatement insert = c.prepareStatement(
                        "INSERT INTO user_tbl (username, email, password_hash, role_id, "
                                + "user_status, email_verified_at, created_at, updated_at) "
                                + "VALUES (?, ?, ?, 1, 'active', NOW(), NOW(), NOW())",
                        Statement.RETURN_GENERATED_KEYS)) {
                    insert.setString(1, username);
                    insert.setString(2, normalizedEmail);
                    insert.setString(3, BCrypt.hashpw(randomPassword, BCrypt.gensalt(12)));
                    insert.executeUpdate();
                    try (ResultSet keys = insert.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Could not create the Google account.");
                        }
                        int id = keys.getInt(1);
                        activity(c, id, "register", null, normalizedEmail, null);
                        activity(c, id, "email_verified", null, normalizedEmail, null);
                        c.commit();
                        return new User(id, username, normalizedEmail, "active",
                                "player", 1, 0, false);
                    }
                }
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static void verifyEmail(int userId) throws SQLException {
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_tbl SET email_verified_at = NOW(), user_status = 'active', "
                            + "updated_at = NOW() WHERE user_id = ? AND user_status = 'pending'")) {
                ps.setInt(1, userId);
                if (ps.executeUpdate() == 0) {
                    try (PreparedStatement check = c.prepareStatement(
                            "SELECT user_status FROM user_tbl WHERE user_id = ?")) {
                        check.setInt(1, userId);
                        try (ResultSet rs = check.executeQuery()) {
                            if (!rs.next() || !"active".equals(rs.getString(1))) {
                                throw new SQLException("This account cannot be activated.");
                            }
                        }
                    }
                } else {
                    activity(c, userId, "email_verified", null, null, null);
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static void completeLogin(User user) throws SQLException {
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_tbl SET last_login_at = NOW(), failed_login_attempts = 0, "
                            + "locked_until = NULL WHERE user_id = ? AND user_status = 'active'")) {
                ps.setInt(1, user.id());
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("The account is no longer active.");
                }
                activity(c, user.id(), "login_success", null, user.email(), null);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    public static boolean twoFactorEnabled(int userId) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COALESCE(two_factor_enabled, 0) FROM user_tbl "
                             + "WHERE user_id = ? AND user_status = 'active'")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    public static void setTwoFactorEnabled(int userId, boolean enabled) throws SQLException {
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_tbl SET two_factor_enabled = ?, updated_at = NOW() "
                            + "WHERE user_id = ? AND user_status = 'active'")) {
                ps.setBoolean(1, enabled);
                ps.setInt(2, userId);
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Could not update two-factor settings.");
                }
                if (enabled) {
                    try (PreparedStatement revoke = c.prepareStatement(
                            "UPDATE user_session SET revoked_at = NOW() "
                                    + "WHERE user_id = ? AND revoked_at IS NULL")) {
                        revoke.setInt(1, userId);
                        revoke.executeUpdate();
                    }
                }
                activity(c, userId, enabled ? "two_factor_enabled" : "two_factor_disabled",
                        null, null, null);
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
        if (enabled) {
            clearToken();
        }
    }

    /** Updates the display name only; the account e-mail address is fixed. */
    public static boolean updateProfile(int userId, String username) throws SQLException {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_tbl SET username = ?, updated_at = NOW() "
                             + "WHERE user_id = ?")) {
            ps.setString(1, username);
            ps.setInt(2, userId);
            boolean ok = ps.executeUpdate() > 0;
            if (ok) {
                activity(userId, "profile_update", null);
            }
            return ok;
        }
    }

    /**
     * Changes the signed-in player's password after verifying the current one.
     * Returns false when the current password does not match.
     */
    public static boolean changePassword(int userId, String currentPlain, String newPlain)
            throws SQLException {
        if (currentPlain == null || currentPlain.isEmpty()) {
            throw new IllegalArgumentException("Enter your current password.");
        }
        if (newPlain == null || !PasswordPolicy.isValid(newPlain)) {
            throw new IllegalArgumentException(PasswordPolicy.requirements());
        }
        try (Connection c = Db.open()) {
            String stored = null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT password_hash FROM user_tbl "
                            + "WHERE user_id = ? AND user_status = 'active'")) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stored = rs.getString(1);
                    }
                }
            }
            if (stored == null || !BCrypt.checkpw(currentPlain, stored)) {
                return false;
            }
            if (BCrypt.checkpw(newPlain, stored)) {
                throw new IllegalArgumentException(
                        "Choose a new password that is different from your current one.");
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_tbl SET password_hash = ?, password_changed_at = NOW(), "
                            + "updated_at = NOW() WHERE user_id = ?")) {
                ps.setString(1, BCrypt.hashpw(newPlain, BCrypt.gensalt(12)));
                ps.setInt(2, userId);
                boolean changed = ps.executeUpdate() > 0;
                if (changed) {
                    activity(userId, "password_changed", null);
                }
                return changed;
            }
        }
    }

    /** Called only after a password-reset OTP has been successfully consumed. */
    public static boolean resetPassword(int userId, String plain) throws SQLException {
        if (!PasswordPolicy.isValid(plain)) {
            throw new IllegalArgumentException(PasswordPolicy.requirements());
        }
        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_tbl SET password_hash = ?, password_changed_at = NOW(), "
                            + "updated_at = NOW() WHERE user_id = ? AND user_status = 'active'")) {
                ps.setString(1, BCrypt.hashpw(plain, BCrypt.gensalt(12)));
                ps.setInt(2, userId);
                boolean changed = ps.executeUpdate() > 0;
                if (changed) {
                    try (PreparedStatement revoke = c.prepareStatement(
                            "UPDATE user_session SET revoked_at = NOW() "
                                    + "WHERE user_id = ? AND revoked_at IS NULL")) {
                        revoke.setInt(1, userId);
                        revoke.executeUpdate();
                    }
                    activity(c, userId, "password_changed", null, null, null);
                }
                c.commit();
                return changed;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    // Remember me: the database stores only a hash; the raw token stays local.
    public static User loginFromToken() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String sql = """
                SELECT u.user_id, u.username, u.email, u.user_status, r.role_name,
                       COALESCE(st.user_level, 1), COALESCE(st.total_exp, 0),
                       COALESCE(u.two_factor_enabled, 0)
                  FROM user_session s
                  JOIN user_tbl u ON u.user_id = s.user_id
                  LEFT JOIN role r ON r.role_id = u.role_id
                  LEFT JOIN user_stats st ON st.user_id = u.user_id
                 WHERE s.token_hash = ? AND s.revoked_at IS NULL
                   AND s.session_type = 'remember_me'
                   AND s.expired_at > NOW() AND u.user_status = 'active'
                   AND COALESCE(u.two_factor_enabled, 0) = 0
                 LIMIT 1
                """;
        try (Connection c = Db.open()) {
            GameSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, hash(raw));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        revokeRawToken(raw);
                        clearToken();
                        return null;
                    }
                    User user = userFrom(rs, true);
                    try (PreparedStatement touch = c.prepareStatement(
                            "UPDATE user_session SET last_used_at = NOW() WHERE token_hash = ?")) {
                        touch.setString(1, hash(raw));
                        touch.executeUpdate();
                    }
                    activity(user.id(), "remember_me_login", null);
                    return user;
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not validate the remembered session.", e);
        } catch (Exception e) {
            throw new IllegalStateException("Could not validate the remembered session.", e);
        }
    }

    public static void saveRememberToken(int userId) throws Exception {
        revokeRememberToken();
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try (Connection c = Db.open()) {
            GameSchema.ensure(c);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO user_session(user_id, token_hash, device_name, "
                            + "last_used_at, expired_at, session_type) "
                            + "VALUES (?, ?, ?, NOW(), DATE_ADD(NOW(), INTERVAL 30 DAY), "
                            + "'remember_me')")) {
                ps.setInt(1, userId);
                ps.setString(2, hash(raw));
                ps.setString(3, deviceName());
                ps.executeUpdate();
            }
            try {
                PREFS.put(TOKEN_KEY, raw);
                PREFS.flush();
            } catch (Exception e) {
                revokeRawToken(raw);
                clearToken();
                throw e;
            }
        }
    }

    public static void revokeRememberToken() {
        String raw = PREFS.get(TOKEN_KEY, null);
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            revokeRawToken(raw);
        } catch (Exception e) {
            System.err.println("[GuessIt] could not revoke the remembered session.");
        } finally {
            clearToken();
        }
    }

    private static void revokeRawToken(String raw) throws Exception {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_session SET revoked_at = NOW() "
                             + "WHERE token_hash = ? AND revoked_at IS NULL")) {
            ps.setString(1, hash(raw));
            ps.executeUpdate();
        }
    }

    private static User userFrom(ResultSet rs, boolean hasTwoFactor) throws SQLException {
        return new User(rs.getInt(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), Levels.levelFor(rs.getInt(7)), rs.getInt(7),
                hasTwoFactor && rs.getBoolean(8));
    }

    private static String uniqueGoogleUsername(Connection c, String displayName)
            throws SQLException {
        String base = displayName == null ? "" : displayName
                .toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9._-]", "");
        if (base.length() < 3) {
            base = "cinephile";
        }
        base = base.substring(0, Math.min(base.length(), 22));
        for (int attempt = 0; attempt < 20; attempt++) {
            byte[] suffixBytes = new byte[4];
            new SecureRandom().nextBytes(suffixBytes);
            String suffix = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(suffixBytes).replace("-", "").replace("_", "")
                    .toLowerCase(java.util.Locale.ROOT);
            String candidate = base + "_" + suffix.substring(0, Math.min(6, suffix.length()));
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT 1 FROM user_tbl WHERE username = ?")) {
                ps.setString(1, candidate);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return candidate;
                    }
                }
            }
        }
        throw new SQLException("Could not allocate a username for this Google account.");
    }

    private static String deviceName() {
        String name = System.getProperty("os.name");
        return name.length() > 100 ? name.substring(0, 100) : name;
    }

    private static void clearToken() {
        PREFS.remove(TOKEN_KEY);
        try {
            PREFS.flush();
        } catch (Exception e) {
            System.err.println("[GuessIt] could not clear the local remember-me token.");
        }
    }

    private static String hash(String raw) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }

    public static void activity(int userId, String event, Long sessionId) {
        activity(userId, event, sessionId, null);
    }

    /** Records an account event, optionally with the reason it failed. */
    public static void activity(int userId, String event, Long sessionId, String failureReason) {
        String sql = """
                INSERT INTO account_activity_log
                    (user_id, email_attempted, event_type, failure_reason, session_id,
                     device_info, created_at)
                VALUES (?, NULL, ?, ?, ?, ?, NOW())
                """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, event);
            ps.setString(3, failureReason);
            if (sessionId == null) {
                ps.setNull(4, java.sql.Types.BIGINT);
            } else {
                ps.setLong(4, sessionId);
            }
            ps.setString(5, deviceName());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[GuessIt] could not record account activity: " + e.getMessage());
        }
    }

    private static void activityAttempt(String email, String reason) {
        String sql = """
                INSERT INTO account_activity_log
                    (user_id, email_attempted, event_type, failure_reason, device_info, created_at)
                VALUES (NULL, ?, 'login_failed', ?, ?, NOW())
                """;
        try (Connection c = Db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, email);
            ps.setString(2, reason);
            ps.setString(3, deviceName());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[GuessIt] could not record failed sign-in activity: " + e.getMessage());
        }
    }

    private static void activity(Connection c, int userId, String event, Long sessionId,
                                 String email, String failureReason) throws SQLException {
        String sql = """
                INSERT INTO account_activity_log
                    (user_id, email_attempted, event_type, failure_reason, session_id,
                     device_info, created_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW())
                """;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, email);
            ps.setString(3, event);
            ps.setString(4, failureReason);
            if (sessionId == null) {
                ps.setNull(5, java.sql.Types.BIGINT);
            } else {
                ps.setLong(5, sessionId);
            }
            ps.setString(6, deviceName());
            ps.executeUpdate();
        }
    }
}
