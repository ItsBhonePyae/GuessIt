package MainApp.admin.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import MainApp.admin.dao.AdminDao;
import MainApp.admin.model.AdminUser;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.controller.AvatarPicker;
import MainApp.dao.AvatarDao;
import MainApp.util.Navigator;
import MainApp.util.Toast;
import javafx.scene.layout.VBox;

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
    @FXML private VBox avatarHost;
    private Runnable onSaved = () -> { };
    private Runnable onLogout = () -> { };
    private AvatarPicker avatarPicker;
    private int selectedAvatarId;
    private int originalAvatarId;

    public void init(Runnable onSaved, Runnable onLogout) {
        this.onSaved = onSaved == null ? () -> { } : onSaved;
        this.onLogout = onLogout == null ? () -> { } : onLogout;
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        emailField.setEditable(false);
        emailField.setFocusTraversable(false);
        AdminUser admin = AdminSession.get();
        if (admin != null) {
            adminIdLabel.setText("Admin #" + admin.id());
            roleLabel.setText(admin.role());
            usernameField.setText(admin.username());
            emailField.setText(admin.email());
            setUpAvatar(admin.id());
        }
    }

    private void setUpAvatar(int adminId) {
        avatarPicker = new AvatarPicker(adminId, false);
        avatarHost.getChildren().add(avatarPicker);
        try {
            selectedAvatarId = AvatarDao.userAvatarId(adminId);
        } catch (SQLException e) {
            selectedAvatarId = 0;
        }
        originalAvatarId = selectedAvatarId;
        avatarPicker.setSelectedId(selectedAvatarId);
        avatarPicker.setOnChange(id -> selectedAvatarId = id);
    }

    @FXML
    void save() {
        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        if (username.isBlank()) {
            statusLabel.setText("Enter a username.");
            return;
        }
        String next = newPasswordField.getText();
        if (next != null && !next.isBlank() && next.length() < 8) {
            statusLabel.setText("New password must be at least 8 characters.");
            return;
        }

        try {
            boolean changed = AdminDao.updateProfile(AdminSession.id(), username);
            if (selectedAvatarId != originalAvatarId) {
                AvatarDao.setUserAvatar(AdminSession.id(), selectedAvatarId);
                originalAvatarId = selectedAvatarId;
                changed = true;
            }
            if (next != null && !next.isBlank()) {
                boolean passwordChanged = AdminDao.changePassword(AdminSession.id(),
                        oldPasswordField.getText() == null ? "" : oldPasswordField.getText(), next);
                if (!passwordChanged) {
                    statusLabel.setText("Profile saved, but password change failed — check current password.");
                    Toast.error(statusLabel, "Could not change password");
                    return;
                }
                changed = true;
            }
            AdminDao.reload(AdminSession.id());
            onSaved.run();
            AdminModalHost.hide();
            if (changed) {
                Toast.success(Navigator.stage(), "Profile saved");
            } else {
                Toast.info(Navigator.stage(), "No changes to save");
            }
        } catch (SQLException e) {
            String message = "Database error: " + e.getMessage();
            statusLabel.setText(message);
            Toast.error(statusLabel, "Could not save profile");
        }
    }

    @FXML
    void cancel() {
        AdminModalHost.hide();
    }

    @FXML
    void logout() {
        AdminModalHost.hide();
        onLogout.run();
    }
}
