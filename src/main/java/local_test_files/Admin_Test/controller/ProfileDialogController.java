package local_test_files.Admin_Test.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import local_test_files.Admin_Test.dao.AdminDao;
import local_test_files.Admin_Test.model.AdminUser;
import local_test_files.Admin_Test.util.AdminSession;

import java.net.URL;
import java.sql.SQLException;
import java.util.ResourceBundle;

/** Profile settings dialog: edits real user_tbl fields and writes admin_log. */
public class ProfileDialogController implements Initializable {

    @FXML private Label adminIdLabel;
    @FXML private Label roleLabel;
    @FXML private TextField usernameField;
    @FXML private TextField emailField;
    @FXML private PasswordField oldPasswordField;
    @FXML private PasswordField newPasswordField;
    @FXML private Label statusLabel;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        AdminUser admin = AdminSession.get();
        if (admin != null) {
            adminIdLabel.setText("Admin #" + admin.id());
            roleLabel.setText(admin.role());
            usernameField.setText(admin.username());
            emailField.setText(admin.email());
        }
    }

    @FXML
    void save() {
        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        String email = emailField.getText() == null ? "" : emailField.getText().trim();
        if (username.isBlank() || !email.matches("[\\w.-]+@[\\w.-]+\\.[A-Za-z]{2,}")) {
            statusLabel.setText("Enter a username and a valid e-mail address.");
            return;
        }
        String next = newPasswordField.getText();
        if (next != null && !next.isBlank() && next.length() < 8) {
            statusLabel.setText("New password must be at least 8 characters.");
            return;
        }

        try {
            boolean changed = AdminDao.updateProfile(AdminSession.id(), username, email);
            if (next != null && !next.isBlank()) {
                changed = AdminDao.changePassword(AdminSession.id(),
                        oldPasswordField.getText() == null ? "" : oldPasswordField.getText(), next)
                        && changed;
                if (!changed) {
                    statusLabel.setText("Profile saved, but password change failed — check current password.");
                    return;
                }
            }
            AdminDao.reload(AdminSession.id());
            statusLabel.setText(changed ? "Saved to user_tbl and admin_log." : "No changes saved.");
        } catch (SQLException e) {
            statusLabel.setText("Database error: " + e.getMessage());
        }
    }

    @FXML
    void cancel() {
        Stage stage = (Stage) usernameField.getScene().getWindow();
        stage.close();
    }
}
