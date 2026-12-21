package MainApp.util;

import MainApp.dao.AuthDao;
import org.mindrot.jbcrypt.BCrypt;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTransientException;

/** Single-use, expiring email codes for account verification, login, and recovery. */
public final class EmailOtpService {
    private static final String OTP_DIGITS = "0123456789";
    private static final int OTP_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 5;
    private static final int EXPIRY_MINUTES = 5;
    private static final int RESEND_WAIT_SECONDS = 60;
    private static final int MAX_HOURLY_CODES = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private EmailOtpService() {
    }

    public enum Verification {
        VERIFIED, INVALID, EXPIRED, ATTEMPTS_EXHAUSTED, NOT_FOUND
    }

    public static void send(int userId, String email, String purpose) throws Exception {
        requirePurpose(purpose);
        String code = generateCode();
        String codeHash = hash(code);

        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement accountLock = c.prepareStatement(
                        "SELECT user_id FROM user_tbl WHERE user_id = ? FOR UPDATE")) {
                    accountLock.setInt(1, userId);
                    try (ResultSet rs = accountLock.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("The account no longer exists.");
                        }
                    }
                }
                try (PreparedStatement recent = c.prepareStatement(
                        "SELECT COUNT(*), COALESCE(MAX(created_at) >= "
                                + "DATE_SUB(NOW(), INTERVAL ? SECOND), 0) "
                                + "FROM user_otp WHERE user_id = ? AND purpose = ? "
                                + "AND created_at >= DATE_SUB(NOW(), INTERVAL 1 HOUR)")) {
                    recent.setInt(1, RESEND_WAIT_SECONDS);
                    recent.setInt(2, userId);
                    recent.setString(3, purpose);
                    try (ResultSet rs = recent.executeQuery()) {
                        if (rs.next() && rs.getInt(1) >= MAX_HOURLY_CODES) {
                            throw new SQLTransientException(
                                    "Too many verification codes were sent. Try again in an hour.");
                        }
                        if (rs.getBoolean(2)) {
                            throw new SQLTransientException(
                                    "Please wait before requesting another code.");
                        }
                    }
                }

                try (PreparedStatement invalidate = c.prepareStatement(
                        "UPDATE user_otp SET used_at = NOW() WHERE user_id = ? "
                                + "AND purpose = ? AND used_at IS NULL")) {
                    invalidate.setInt(1, userId);
                    invalidate.setString(2, purpose);
                    invalidate.executeUpdate();
                }
                try (PreparedStatement insert = c.prepareStatement(
                        "INSERT INTO user_otp "
                                + "(user_id, purpose, code_hash, sent_to, attempts, "
                                + "max_attempts, expires_at) "
                                + "VALUES (?, ?, ?, ?, 0, ?, DATE_ADD(NOW(), INTERVAL ? MINUTE))")) {
                    insert.setInt(1, userId);
                    insert.setString(2, purpose);
                    insert.setString(3, codeHash);
                    insert.setString(4, email);
                    insert.setInt(5, MAX_ATTEMPTS);
                    insert.setInt(6, EXPIRY_MINUTES);
                    insert.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }

        try {
            EmailService.sendOtp(email, purpose, code);
            AuthDao.activity(userId, "otp_sent", null);
        } catch (Exception e) {
            invalidateCode(userId, purpose, codeHash);
            throw e;
        }
    }

    public static Verification verify(int userId, String purpose, String input)
            throws Exception {
        requirePurpose(purpose);
        if (input == null || !input.matches("\\d{" + OTP_LENGTH + "}")) {
            return Verification.INVALID;
        }
        String inputHash = hash(input);

        try (Connection c = Db.open()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT otp_id, code_hash, attempts, max_attempts, "
                            + "(expires_at > NOW()) "
                            + "FROM user_otp WHERE user_id = ? AND purpose = ? "
                            + "AND used_at IS NULL ORDER BY otp_id DESC LIMIT 1 FOR UPDATE")) {
                ps.setInt(1, userId);
                ps.setString(2, purpose);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        c.commit();
                        AuthDao.activity(userId, "otp_failed", null, "No active code");
                        return Verification.NOT_FOUND;
                    }
                    int otpId = rs.getInt(1);
                    String expectedHash = rs.getString(2);
                    int attempts = rs.getInt(3);
                    int maxAttempts = rs.getInt(4);
                    if (!rs.getBoolean(5)) {
                        consume(c, otpId);
                        c.commit();
                        AuthDao.activity(userId, "otp_failed", null, "Code expired");
                        return Verification.EXPIRED;
                    }
                    if (attempts >= maxAttempts) {
                        consume(c, otpId);
                        c.commit();
                        AuthDao.activity(userId, "otp_failed", null, "Too many incorrect codes");
                        return Verification.ATTEMPTS_EXHAUSTED;
                    }

                    boolean matches = expectedHash != null && expectedHash.startsWith("$2")
                            && BCrypt.checkpw(input, expectedHash);
                    if (matches) {
                        consume(c, otpId);
                        c.commit();
                        AuthDao.activity(userId, "otp_verified", null);
                        return Verification.VERIFIED;
                    }

                    int nextAttempts = attempts + 1;
                    try (PreparedStatement update = c.prepareStatement(
                            "UPDATE user_otp SET attempts = ?, "
                                    + "used_at = CASE WHEN ? >= max_attempts THEN NOW() ELSE used_at END "
                                    + "WHERE otp_id = ?")) {
                        update.setInt(1, nextAttempts);
                        update.setInt(2, nextAttempts);
                        update.setInt(3, otpId);
                        update.executeUpdate();
                    }
                    c.commit();
                    AuthDao.activity(userId, "otp_failed", null,
                            nextAttempts >= maxAttempts
                                    ? "Too many incorrect codes"
                                    : "Incorrect verification code");
                    return nextAttempts >= maxAttempts
                            ? Verification.ATTEMPTS_EXHAUSTED : Verification.INVALID;
                }
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static void consume(Connection c, int otpId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE user_otp SET used_at = NOW() WHERE otp_id = ? AND used_at IS NULL")) {
            ps.setInt(1, otpId);
            ps.executeUpdate();
        }
    }

    private static void invalidateCode(int userId, String purpose, String codeHash) {
        try (Connection c = Db.open();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE user_otp SET used_at = NOW() WHERE user_id = ? "
                             + "AND purpose = ? AND code_hash = ? AND used_at IS NULL")) {
            ps.setInt(1, userId);
            ps.setString(2, purpose);
            ps.setString(3, codeHash);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[GuessIt] could not invalidate an undelivered verification code.");
        }
    }

    private static String generateCode() {
        StringBuilder result = new StringBuilder(OTP_LENGTH);
        for (int i = 0; i < OTP_LENGTH; i++) {
            result.append(OTP_DIGITS.charAt(RANDOM.nextInt(OTP_DIGITS.length())));
        }
        return result.toString();
    }

    private static String hash(String code) {
        return BCrypt.hashpw(code, BCrypt.gensalt(10));
    }

    private static void requirePurpose(String purpose) {
        if (!"email_verify".equals(purpose) && !"password_reset".equals(purpose)
                && !"two_factor".equals(purpose)) {
            throw new IllegalArgumentException("Unsupported verification purpose.");
        }
    }
}
