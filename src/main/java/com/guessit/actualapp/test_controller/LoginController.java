package com.guessit.actualapp.test_controller;

import com.guessit.actualapp.db.Database;
import com.guessit.actualapp.db.Passwords;
import com.guessit.actualapp.db.RememberMe;
import com.guessit.actualapp.db.Validation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.util.Duration;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ResourceBundle;

/**
 * Sign-in controller for {@code fxml_view/Login.fxml}.
 *
 * <p>Everything the screen needs lives here: live field feedback, credential
 * lookup, lockout handling, session creation, "remember ticket" and the audit
 * rows written to {@code account_activity_log}.</p>
 */
public class LoginController implements Initializable {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int LOCK_MINUTES = 15;
    private static final int REMEMBER_DAYS = 30;

    @FXML
    private HBox identifierWrap;
    @FXML
    private HBox passwordWrap;
    @FXML
    private TextField identifierField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private CheckBox rememberBox;
    @FXML
    private Label statusLabel;
    @FXML
    private Button loginButton;
    @FXML
    private Label signInTab;
    @FXML
    private Label registerTab;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        identifierField.textProperty().addListener((obs, old, value) -> {
            refreshIdentifierMark();
            setStatus(" ", "info");
        });
        passwordField.textProperty().addListener((obs, old, value) -> {
            refreshPasswordMark();
            setStatus(" ", "info");
        });

        signInTab.setCursor(Cursor.HAND);
        registerTab.setCursor(Cursor.HAND);

        rememberBox.setSelected(RememberMe.hasToken());
        Platform.runLater(this::tryRememberedLogin);
    }

    // ------------------------------------------------------------------ live marks

    private void refreshIdentifierMark() {
        String value = text(identifierField);
        if (value.isEmpty()) {
            mark(identifierWrap, null);
            return;
        }
        mark(identifierWrap, Validation.isIdentifier(value));
    }

    private void refreshPasswordMark() {
        // On sign-in any non-empty password is accepted by the UI; the real
        // policy is enforced when the account is created.
        mark(passwordWrap, text(passwordField).isEmpty() ? null : Boolean.TRUE);
    }

    private static void mark(HBox wrap, Boolean valid) {
        if (wrap == null) {
            return;
        }
        wrap.getStyleClass().removeAll("field-valid", "field-invalid");
        if (valid != null) {
            wrap.getStyleClass().add(valid ? "field-valid" : "field-invalid");
        }
    }

    private void setStatus(String message, String kind) {
        statusLabel.setText(message);
        statusLabel.getStyleClass().removeAll("status-ok", "status-error", "status-info");
        statusLabel.getStyleClass().add("status-" + kind);
    }

    // ------------------------------------------------------------------ actions

    /** Bound to ENTER THEATER and to Enter inside both fields. */
    @FXML
    public void handleLogin() {
        String identifier = text(identifierField);
        String password = passwordField.getText() == null ? "" : passwordField.getText();

        refreshIdentifierMark();
        refreshPasswordMark();

        if (identifier.isEmpty() || password.isEmpty()) {
            setStatus("Enter your email/username and password.", "error");
            return;
        }
        if (!Database.isOnline()) {
            setStatus("MySQL is not running - start the server and retry.", "error");
            return;
        }

        setBusy(true);
        try (Connection c = Database.getConnection()) {
            Account account = findAccount(c, identifier);
            if (account == null) {
                log(c, null, identifier, "login_failed", "unknown_account", null);
                setStatus("No account with that email or username.", "error");
                return;
            }
            if (account.lockedUntil != null && account.lockedUntil.isAfter(LocalDateTime.now())) {
                log(c, account.userId, account.email, "login_failed", "account_locked", null);
                setStatus("Account locked until " + account.lockedUntil + ".", "error");
                return;
            }
            if (!"active".equals(account.status)) {
                log(c, account.userId, account.email, "login_failed", "status_" + account.status, null);
                setStatus("This account is " + account.status + ".", "error");
                return;
            }
            if (!Passwords.matches(password, account.passwordHash)) {
                onWrongPassword(c, account, identifier);
                return;
            }
            onSuccess(c, account, identifier);
        } catch (SQLException e) {
            setStatus("Database error: " + e.getMessage(), "error");
            e.printStackTrace();
        } finally {
            setBusy(false);
        }
    }

    /** "Sign In" tab is already active; this only exists so the label is clickable. */
    @FXML
    public void openLogin() {
        // already on the sign-in tab
    }

    /** "Register" tab: swap the scene root to the register ticket. */
    @FXML
    public void openRegister() {
        swapRoot("Register.fxml");
    }

    /** Called by the register screen after a successful insert. */
    public void prefill(String identifier, String message) {
        identifierField.setText(identifier);
        passwordField.clear();
        passwordField.requestFocus();
        if (message != null) {
            setStatus(message, "ok");
        }
    }

    // ------------------------------------------------------------------ login steps

    private void onWrongPassword(Connection c, Account account, String identifier) throws SQLException {
        int attempts = (account.failedAttempts == null ? 0 : account.failedAttempts) + 1;
        LocalDateTime lockUntil = attempts >= MAX_FAILED_ATTEMPTS
            ? LocalDateTime.now().plusMinutes(LOCK_MINUTES)
            : null;

        try (PreparedStatement ps = c.prepareStatement(
            "UPDATE user_tbl SET failed_login_attempts = ?, locked_until = ? WHERE user_id = ?")) {
            ps.setInt(1, attempts);
            ps.setObject(2, lockUntil);
            ps.setInt(3, account.userId);
            ps.executeUpdate();
        }

        log(c, account.userId, account.email, "login_failed", "wrong_password", null);
        passwordField.clear();
        mark(passwordWrap, null);

        if (lockUntil != null) {
            log(c, account.userId, account.email, "account_locked", "too_many_failed_attempts", null);
            setStatus("Too many failed attempts. Locked for " + LOCK_MINUTES + " minutes.", "error");
        } else {
            setStatus("Wrong password. Attempt " + attempts + " of " + MAX_FAILED_ATTEMPTS + ".", "error");
        }
    }

    private void onSuccess(Connection c, Account account, String identifier) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        boolean remember = rememberBox.isSelected();
        LocalDateTime expiresAt = now.plusDays(remember ? REMEMBER_DAYS : 1);
        String rawToken = RememberMe.newToken();
        String tokenHash = Passwords.tokenHash(rawToken);

        long sessionId;
        try (PreparedStatement ps = c.prepareStatement(
            "INSERT INTO user_session (user_id, token_hash, device_name, last_used_at, expired_at) "
                + "VALUES (?, ?, ?, ?, ?)",
            Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, account.userId);
            ps.setString(2, tokenHash);
            ps.setString(3, deviceName());
            ps.setObject(4, now);
            ps.setObject(5, expiresAt);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                sessionId = keys.getLong(1);
            }
        }

        try (PreparedStatement ps = c.prepareStatement(
            "UPDATE user_tbl SET failed_login_attempts = 0, locked_until = NULL, "
                + "last_login_at = ?, updated_at = ? WHERE user_id = ?")) {
            ps.setObject(1, now);
            ps.setObject(2, now);
            ps.setInt(3, account.userId);
            ps.executeUpdate();
        }

        log(c, account.userId, account.email, "login_success", null, sessionId);
        if (remember) {
            log(c, account.userId, account.email, "remember_me_login", "token_issued", sessionId);
            RememberMe.save(account.userId, rawToken, expiresAt);
        } else {
            RememberMe.clear();
        }

        AuthState.set(account.userId, account.username, sessionId);
        setStatus("Welcome back, " + account.username + ".", "ok");
        openMenuSoon();
    }

    /** Re-uses a stored token so "remember ticket" skips the form next launch. */
    private void tryRememberedLogin() {
        RememberMe.Session saved = RememberMe.load();
        if (saved == null) {
            return;
        }
        if (saved.getExpiresAt().isBefore(LocalDateTime.now())) {
            RememberMe.clear();
            return;
        }

        try (Connection c = Database.getConnection();
             PreparedStatement ps = c.prepareStatement(
                 "SELECT s.session_id, s.expired_at, s.revoked_at, u.user_id, u.username, u.email, u.user_status "
                     + "FROM user_session s JOIN user_tbl u ON u.user_id = s.user_id "
                     + "WHERE s.token_hash = ? LIMIT 1")) {
            ps.setString(1, Passwords.tokenHash(saved.getToken()));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    RememberMe.clear();
                    return;
                }
                LocalDateTime expiredAt = rs.getObject("expired_at", LocalDateTime.class);
                LocalDateTime revokedAt = rs.getObject("revoked_at", LocalDateTime.class);
                String status = rs.getString("user_status");
                if (revokedAt != null || expiredAt.isBefore(LocalDateTime.now()) || !"active".equals(status)) {
                    RememberMe.clear();
                    return;
                }
                long sessionId = rs.getLong("session_id");
                int userId = rs.getInt("user_id");
                String username = rs.getString("username");
                String email = rs.getString("email");

                try (PreparedStatement touch = c.prepareStatement(
                    "UPDATE user_session SET last_used_at = ? WHERE session_id = ?")) {
                    touch.setObject(1, LocalDateTime.now());
                    touch.setLong(2, sessionId);
                    touch.executeUpdate();
                }
                log(c, userId, email, "remember_me_login", "auto_login", sessionId);
                AuthState.set(userId, username, sessionId);
                setStatus("Welcome back, " + username + ".", "ok");
                openMenuSoon();
            }
        } catch (SQLException e) {
            // Silently fall back to the manual form.
            RememberMe.clear();
        }
    }

    // ------------------------------------------------------------------ db helpers

    private Account findAccount(Connection c, String identifier) throws SQLException {
        String sql = "SELECT user_id, username, email, role_id, user_status, password_hash, "
            + "failed_login_attempts, locked_until FROM user_tbl "
            + "WHERE username = ? OR email = ? LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, identifier);
            ps.setString(2, identifier);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Account account = new Account();
                account.userId = rs.getInt("user_id");
                account.username = rs.getString("username");
                account.email = rs.getString("email");
                account.passwordHash = rs.getString("password_hash");
                account.status = rs.getString("user_status");
                int failed = rs.getInt("failed_login_attempts");
                account.failedAttempts = rs.wasNull() ? null : failed;
                account.lockedUntil = rs.getObject("locked_until", LocalDateTime.class);
                return account;
            }
        }
    }

    private void log(Connection c, Integer userId, String email, String event, String reason, Long sessionId) {
        String sql = "INSERT INTO account_activity_log "
            + "(user_id, email_attempted, event_type, failure_reason, session_id, device_info) "
            + "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (userId == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, userId);
            }
            ps.setString(2, truncate(email, 255));
            ps.setString(3, event);
            ps.setString(4, reason);
            if (sessionId == null) {
                ps.setNull(5, Types.BIGINT);
            } else {
                ps.setLong(5, sessionId);
            }
            ps.setString(6, deviceName());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[auth] audit log failed: " + e.getMessage());
        }
    }

    private static String deviceName() {
        String value = "GuessIt Desktop - " + System.getProperty("os.name", "unknown")
            + " - " + System.getProperty("user.name", "user");
        return truncate(value, 100);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    private void setBusy(boolean busy) {
        loginButton.setDisable(busy);
        loginButton.setText(busy ? "CHECKING..." : "ENTER THEATER");
    }

    private void openMenuSoon() {
        PauseTransition pause = new PauseTransition(Duration.millis(700));
        pause.setOnFinished(e -> swapRoot("Menu.fxml"));
        pause.play();
    }

    private void swapRoot(String fxmlName) {
        try {
            URL url = locate(fxmlName);
            if (url == null) {
                setStatus("Missing view: " + fxmlName, "error");
                return;
            }
            FXMLLoader loader = new FXMLLoader(url);
            Parent root = loader.load();
            Scene scene = statusLabel.getScene();
            if (scene != null) {
                scene.setRoot(root);
            }
        } catch (Exception e) {
            setStatus("Could not open " + fxmlName + ": " + e.getMessage(), "error");
        }
    }

    /** FXML lives under {@code src/main/java} in this project, so try both locations. */
    static URL locate(String fxmlName) {
        URL resource = LoginController.class.getResource("/com/guessit/actualapp/fxml_view/" + fxmlName);
        if (resource != null) {
            return resource;
        }
        String base = "src/main/java/com/guessit/actualapp/fxml_view/" + fxmlName;
        for (String candidate : new String[]{base, "../" + base, "../../" + base}) {
            Path path = Paths.get(candidate);
            if (path.toFile().isFile()) {
                try {
                    return path.toUri().toURL();
                } catch (MalformedURLException ignored) {
                    // try next
                }
            }
        }
        return null;
    }

    private static final class Account {
        int userId;
        String username;
        String email;
        String passwordHash;
        String status;
        Integer failedAttempts;
        LocalDateTime lockedUntil;
    }
}
