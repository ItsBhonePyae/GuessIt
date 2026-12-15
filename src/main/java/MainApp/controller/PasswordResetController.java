package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.PasswordPolicy;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;

/** Validates and saves a password after the reset OTP has been accepted. */
public class PasswordResetController {

    @FXML private Label emailLabel;
    @FXML private Label statusLabel;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField confirmPasswordField;

    private User account;
    private Stage stage;
    private boolean saved;

    void init(User user, Stage owner) {
        account = user;
        stage = owner;
        emailLabel.setText(user.email());
    }

    boolean isSaved() {
        return saved;
    }

    @FXML
    void onSave() {
        String password = newPasswordField.getText();
        String confirmation = confirmPasswordField.getText();
        if (!PasswordPolicy.isValid(password)) {
            statusLabel.setText(PasswordPolicy.requirements());
            return;
        }
        if (!password.equals(confirmation)) {
            statusLabel.setText("The passwords do not match.");
            confirmPasswordField.requestFocus();
            return;
        }

        try {
            if (!AuthDao.resetPassword(account.id(), password)) {
                statusLabel.setText("The password could not be changed. Try again.");
                return;
            }
            saved = true;
            stage.close();
        } catch (Exception e) {
            String message = e.getMessage();
            statusLabel.setText(message == null || message.isBlank()
                    ? "Could not update your password. Please try again." : message);
        }
    }

    @FXML
    void onCancel() {
        stage.close();
    }
}
