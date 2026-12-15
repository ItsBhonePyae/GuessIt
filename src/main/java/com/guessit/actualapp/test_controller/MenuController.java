package com.guessit.actualapp.test_controller;

import com.guessit.actualapp.db.Database;
import com.guessit.actualapp.db.RememberMe;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.Cursor;

import java.net.URL;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;

/**
 * Minimal controller shared by the post-login design copies (Menu, History, Movie).
 * Only logout is wired; every other control on those pages stays a static preview.
 */
public class MenuController {

    @FXML
    private Button logoutButton;
    @FXML
    private Label logoutLabel;

    @FXML
    public void handleLogout() {
        if (AuthState.sessionId != null) {
            try (Connection c = Database.getConnection()) {
                try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE user_session SET revoked_at = ? WHERE session_id = ?")) {
                    ps.setObject(1, LocalDateTime.now());
                    ps.setLong(2, AuthState.sessionId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO account_activity_log "
                        + "(user_id, email_attempted, event_type, failure_reason, session_id, device_info) "
                        + "VALUES (?, ?, 'logout', NULL, ?, ?)")) {
                    ps.setInt(1, AuthState.userId);
                    ps.setString(2, AuthState.username);
                    ps.setLong(3, AuthState.sessionId);
                    ps.setString(4, "GuessIt Desktop");
                    ps.executeUpdate();
                }
            } catch (Exception e) {
                System.err.println("[logout] " + e.getMessage());
            }
        }

        AuthState.clear();
        RememberMe.clear();

        try {
            URL url = LoginController.locate("Login.fxml");
            if (url == null) {
                return;
            }
            Parent root = new FXMLLoader(url).load();
            javafx.scene.Node node = logoutButton != null ? logoutButton : logoutLabel;
            if (node != null && node.getScene() != null) {
                node.getScene().setRoot(root);
            }
        } catch (Exception e) {
            System.err.println("[logout] could not reopen login: " + e.getMessage());
        }
    }

    @FXML
    public void initialize() {
        if (logoutButton != null) {
            logoutButton.setCursor(Cursor.HAND);
        }
        if (logoutLabel != null) {
            logoutLabel.setCursor(Cursor.HAND);
        }
    }
}
