package com.guessit.actualapp.test_controller;

import com.guessit.actualapp.db.Database;
import com.guessit.actualapp.db.Passwords;
import com.guessit.actualapp.db.Validation;
import javafx.animation.PauseTransition;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Cursor;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.util.Duration;

import java.net.URL;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ResourceBundle;

/**
 * Sign-up controller for {@code fxml_view/Register.fxml}.
 *
 * <p>Live per-field validation (green border when the value is acceptable),
 * username/e-mail uniqueness checks against MySQL, and a transactional insert
 * that also creates the {@code user_stats} / {@code user_preference} rows and
 * writes the {@code register} audit entry.</p>
 */
public class RegisterController implements Initializable {

    @FXML
    private HBox usernameWrap;
    @FXML
    private HBox emailWrap;
    @FXML
    private HBox passwordWrap;
    @FXML
    private HBox confirmWrap;
    @FXML
    private TextField usernameField;
    @FXML
    private TextField emailField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private PasswordField confirmField;
    @FXML
    private Label statusLabel;
    @FXML
    private Button createButton;
    @FXML
    private Label signInTab;
    @FXML
    private Label registerTab;

    private final PauseTransition usernameDebounce = new PauseTransition(Duration.millis(320));
    private final PauseTransition emailDebounce = new PauseTransition(Duration.millis(320));

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        usernameDebounce.setOnFinished(e -> {
            if (validateUsername(true)) {
                clearStatusFor("taken", "Screen name");
            }
        });
        emailDebounce.setOnFinished(e -> {
            if (validateEmail(true)) {
                clearStatusFor("e-mail");
            }
        });

        usernameField.textProperty().addListener((obs, old, value) -> {
            usernameDebounce.playFromStart();
            setStatus(" ", "info");
        });
        emailField.textProperty().addListener((obs, old, value) -> {
            emailDebounce.playFromStart();
            setStatus(" ", "info");
        });
        passwordField.textProperty().addListener((obs, old, value) -> {
            validatePassword();
            validateConfirm();
            setStatus(" ", "info");
        });
        confirmField.textProperty().addListener((obs, old, value) -> {
            validateConfirm();
            setStatus(" ", "info");
        });

        signInTab.setCursor(Cursor.HAND);
    }

    // ------------------------------------------------------------------ live marks

    private boolean validateUsername(boolean queryDatabase) {
        String value = text(usernameField);
        if (value.isEmpty()) {
            mark(usernameWrap, null);
            return false;
        }
        if (!Validation.isUsername(value)) {
            mark(usernameWrap, false);
            setStatus("Screen name: 3-30 letters, numbers, dot or underscore.", "error");
            return false;
        }
        if (queryDatabase && isTaken("username", value)) {
            mark(usernameWrap, false);
            setStatus("\"" + value + "\" is already taken.", "error");
            return false;
        }
        mark(usernameWrap, true);
        return true;
    }

    private boolean validateEmail(boolean queryDatabase) {
        String value = text(emailField);
        if (value.isEmpty()) {
            mark(emailWrap, null);
            return false;
        }
        if (!Validation.isEmail(value)) {
            mark(emailWrap, false);
            setStatus("That e-mail address does not look right.", "error");
            return false;
        }
        if (queryDatabase && isTaken("email", value)) {
            mark(emailWrap, false);
            setStatus("An account with that e-mail already exists.", "error");
            return false;
        }
        mark(emailWrap, true);
        return true;
    }

    private boolean validatePassword() {
        String value = passwordField.getText() == null ? "" : passwordField.getText();
        if (value.isEmpty()) {
            mark(passwordWrap, null);
            return false;
        }
        String problem = Validation.passwordProblem(value);
        mark(passwordWrap, problem == null);
        if (problem != null) {
            setStatus(problem, "error");
        }
        return problem == null;
    }

    private boolean validateConfirm() {
        String password = passwordField.getText() == null ? "" : passwordField.getText();
        String confirm = confirmField.getText() == null ? "" : confirmField.getText();
        if (confirm.isEmpty()) {
            mark(confirmWrap, null);
            return false;
        }
        boolean ok = confirm.equals(password) && Validation.isPassword(confirm);
        mark(confirmWrap, ok);
        if (!ok) {
            setStatus(confirm.equals(password) ? "Password does not meet the rules." : "Passwords do not match.", "error");
        }
        return ok;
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

    /** Clears the status line when it currently shows one of the given fragments. */
    private void clearStatusFor(String... fragments) {
        String current = statusLabel.getText();
        if (current == null || current.isBlank()) {
            return;
        }
        for (String fragment : fragments) {
            if (current.contains(fragment)) {
                setStatus(" ", "info");
                return;
            }
        }
    }

    // ------------------------------------------------------------------ actions

    /** Bound to CREATE TICKET and to Enter on the confirm field. */
    @FXML
    public void handleRegister() {
        String username = text(usernameField);
        String email = text(emailField);
        String password = passwordField.getText() == null ? "" : passwordField.getText();

        boolean usernameOk = validateUsername(true);
        boolean emailOk = validateEmail(true);
        boolean passwordOk = validatePassword();
        boolean confirmOk = validateConfirm();

        if (!usernameOk || !emailOk || !passwordOk || !confirmOk) {
            if (statusLabel.getText() == null || statusLabel.getText().isBlank()) {
                setStatus("Check the highlighted fields.", "error");
            }
            return;
        }
        if (!Database.isOnline()) {
            setStatus("MySQL is not running - start the server and retry.", "error");
            return;
        }

        setBusy(true);
        try (Connection c = Database.getConnection()) {
            c.setAutoCommit(false);
            try {
                // Re-check inside the transaction so two windows cannot both win.
                if (isTaken(c, "username", username)) {
                    c.rollback();
                    mark(usernameWrap, false);
                    setStatus("\"" + username + "\" was just taken.", "error");
                    return;
                }
                if (isTaken(c, "email", email)) {
                    c.rollback();
                    mark(emailWrap, false);
                    setStatus("That e-mail is already registered.", "error");
                    return;
                }

                int roleId = playerRoleId(c);
                int userId;
                try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO user_tbl (email, username, full_name, password_hash, avatar_id, role_id, "
                        + "user_status, email_verified_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, NULL, ?, 'active', NOW(), NOW(), NOW())",
                    Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, email);
                    ps.setString(2, username);
                    ps.setString(3, username);
                    ps.setString(4, Passwords.hash(password));
                    ps.setInt(5, roleId);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        userId = keys.getInt(1);
                    }
                }

                try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO user_stats (user_id) VALUES (?)")) {
                    ps.setInt(1, userId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO user_preference (user_id) VALUES (?)")) {
                    ps.setInt(1, userId);
                    ps.executeUpdate();
                }

                log(c, userId, email, "register", "self_signup");
                c.commit();

                setStatus("Ticket created. Sign in to continue.", "ok");
                openLoginSoon(username);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            setStatus("Database error: " + e.getMessage(), "error");
            e.printStackTrace();
        } finally {
            setBusy(false);
        }
    }

    /** "Sign In" tab. */
    @FXML
    public void openLogin() {
        openLoginSoon(null);
    }

    // ------------------------------------------------------------------ db helpers

    /**
     * True when {@code column} already holds {@code value}. Opens its own
     * connection; the transactional variant is used on submit.
     */
    private boolean isTaken(String column, String value) {
        if (!Database.isOnline()) {
            return false;
        }
        try (Connection c = Database.getConnection()) {
            return isTaken(c, column, value);
        } catch (SQLException e) {
            System.err.println("[register] uniqueness check failed: " + e.getMessage());
            return false;
        }
    }

    private boolean isTaken(Connection c, String column, String value) throws SQLException {
        // column is a hard-coded identifier, never user input
        String sql = "SELECT 1 FROM user_tbl WHERE " + column + " = ? LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private int playerRoleId(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
            "SELECT role_id FROM role WHERE role_name = 'player' LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
            "INSERT INTO role (role_name) VALUES ('player')", Statement.RETURN_GENERATED_KEYS)) {
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    private void log(Connection c, int userId, String email, String event, String reason) {
        String sql = "INSERT INTO account_activity_log "
            + "(user_id, email_attempted, event_type, failure_reason, session_id, device_info) "
            + "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setString(2, email);
            ps.setString(3, event);
            ps.setString(4, reason);
            ps.setNull(5, Types.BIGINT);
            ps.setString(6, deviceName());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[register] audit log failed: " + e.getMessage());
        }
    }

    private static String deviceName() {
        String value = "GuessIt Desktop - " + System.getProperty("os.name", "unknown")
            + " - " + System.getProperty("user.name", "user");
        return value.length() <= 100 ? value : value.substring(0, 100);
    }

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    private void setBusy(boolean busy) {
        createButton.setDisable(busy);
        createButton.setText(busy ? "CREATING..." : "CREATE TICKET");
    }

    private void openLoginSoon(String prefill) {
        PauseTransition pause = new PauseTransition(Duration.millis(prefill == null ? 0 : 700));
        pause.setOnFinished(e -> swapToLogin(prefill));
        pause.play();
    }

    private void swapToLogin(String prefill) {
        try {
            URL url = LoginController.locate("Login.fxml");
            if (url == null) {
                setStatus("Missing view: Login.fxml", "error");
                return;
            }
            FXMLLoader loader = new FXMLLoader(url);
            Parent root = loader.load();
            if (prefill != null && loader.getController() instanceof LoginController) {
                ((LoginController) loader.getController())
                    .prefill(prefill, "Ticket created - sign in as " + prefill + ".");
            }
            Scene scene = statusLabel.getScene();
            if (scene != null) {
                scene.setRoot(root);
            }
        } catch (Exception e) {
            setStatus("Could not open Login.fxml: " + e.getMessage(), "error");
        }
    }
}
