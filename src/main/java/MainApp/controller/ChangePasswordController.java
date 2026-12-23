package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Navigator;
import MainApp.util.PasswordPolicy;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;

/** Themed modal for changing the signed-in player's own password. */
public class ChangePasswordController {

    @FXML private PasswordField currentPasswordField;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField confirmPasswordField;
    @FXML private Label errorLabel;

    private Stage stage;

    @FXML
    void initialize() {
        Platform.runLater(() -> {
            if (currentPasswordField != null) {
                currentPasswordField.requestFocus();
            }
        });
        currentPasswordField.textProperty().addListener((obs, a, b) -> errorLabel.setText(""));
        newPasswordField.textProperty().addListener((obs, a, b) -> errorLabel.setText(""));
        confirmPasswordField.textProperty().addListener((obs, a, b) -> errorLabel.setText(""));
        confirmPasswordField.setOnAction(event -> onUpdate());
    }

    void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onUpdate() {
        User user = Session.user();
        if (user == null) {
            errorLabel.setText("Sign in to change your password.");
            return;
        }
        String current = currentPasswordField.getText() == null
                ? "" : currentPasswordField.getText();
        String next = newPasswordField.getText() == null
                ? "" : newPasswordField.getText();
        String confirm = confirmPasswordField.getText() == null
                ? "" : confirmPasswordField.getText();

        if (current.isEmpty()) {
            errorLabel.setText("Enter your current password.");
            currentPasswordField.requestFocus();
            return;
        }
        if (next.isEmpty()) {
            errorLabel.setText("Enter a new password.");
            newPasswordField.requestFocus();
            return;
        }
        if (!PasswordPolicy.isValid(next)) {
            errorLabel.setText(PasswordPolicy.requirements());
            newPasswordField.requestFocus();
            return;
        }
        if (!next.equals(confirm)) {
            errorLabel.setText("The new passwords do not match.");
            confirmPasswordField.requestFocus();
            return;
        }
        if (next.equals(current)) {
            errorLabel.setText("Choose a new password that is different from your current one.");
            newPasswordField.requestFocus();
            return;
        }

        try {
            if (!AuthDao.changePassword(user.id(), current, next)) {
                errorLabel.setText("Your current password is incorrect.");
                currentPasswordField.requestFocus();
                return;
            }
            close();
            Toast.success(Navigator.stage(), "Password updated");
        } catch (IllegalArgumentException e) {
            errorLabel.setText(e.getMessage());
        } catch (Exception e) {
            String message = e.getMessage();
            errorLabel.setText(message == null || message.isBlank()
                    ? "Could not update your password. Please try again." : message);
        }
    }

    @FXML
    void onCancel() {
        close();
    }

    private void close() {
        if (stage != null) {
            stage.close();
        }
    }
}
