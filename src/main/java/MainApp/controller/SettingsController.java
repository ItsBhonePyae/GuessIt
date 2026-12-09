package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Session;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;

/** Settings controls that persist to supported account database fields. */
public class SettingsController {

    @FXML private Label accountEmail;
    @FXML private Label statusLabel;
    @FXML private Label errorLabel;
    @FXML private ToggleButton twoFactorToggle;

    private Stage stage;
    private boolean twoFactorEnabled;

    @FXML
    void initialize() {
        User user = Session.user();
        if (user == null) {
            twoFactorToggle.setDisable(true);
            errorLabel.setText("Sign in to manage account settings.");
            return;
        }

        accountEmail.setText(user.email());
        try {
            twoFactorEnabled = AuthDao.twoFactorEnabled(user.id());
            showTwoFactorState();
        } catch (Exception e) {
            twoFactorToggle.setDisable(true);
            showError(e);
        }
    }

    void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onToggleTwoFactor() {
        User user = Session.user();
        if (user == null) {
            twoFactorToggle.setSelected(false);
            return;
        }

        boolean requestedState = twoFactorToggle.isSelected();
        try {
            AuthDao.setTwoFactorEnabled(user.id(), requestedState);
            twoFactorEnabled = requestedState;
            Session.signIn(new User(user.id(), user.username(), user.email(), user.status(),
                    user.role(), user.level(), user.totalExp(), requestedState));
            errorLabel.setText("");
            showTwoFactorState();
        } catch (Exception e) {
            twoFactorToggle.setSelected(twoFactorEnabled);
            showError(e);
        }
    }

    @FXML
    void onClose() {
        if (stage != null) stage.close();
    }

    private void showTwoFactorState() {
        twoFactorToggle.setSelected(twoFactorEnabled);
        twoFactorToggle.setText(twoFactorEnabled ? "ON" : "OFF");
        statusLabel.setText(twoFactorEnabled
                ? "A verification code is required when you sign in."
                : "Password-only sign-in is enabled.");
    }

    private void showError(Exception e) {
        String message = e.getMessage();
        errorLabel.setText(message == null || message.isBlank()
                ? "Could not read or update this setting." : message);
    }
}
