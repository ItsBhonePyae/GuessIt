package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Session;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Locale;

/** Profile fields and account settings backed by the existing user tables. */
public class ProfileController {

    @FXML private Label avatarLetter;
    @FXML private Label statusLabel;
    @FXML private Label roleLabel;
    @FXML private Label levelLabel;
    @FXML private Label expLabel;
    @FXML private Label errorLabel;
    @FXML private TextField usernameField;
    @FXML private TextField emailField;

    private Stage stage;

    @FXML
    void initialize() {
        User user = Session.user();
        if (user == null) {
            errorLabel.setText("Sign in to edit your profile.");
            return;
        }
        avatarLetter.setText(user.username().substring(0, 1).toUpperCase(Locale.ROOT));
        usernameField.setText(user.username());
        emailField.setText(user.email());
        statusLabel.setText(value(user.status()));
        roleLabel.setText(value(user.role()));
        levelLabel.setText(String.valueOf(user.level()));
        expLabel.setText(String.valueOf(user.totalExp()));
    }

    void setStage(Stage value) {
        stage = value;
    }

    @FXML
    void onSave() {
        User user = Session.user();
        if (user == null) {
            showError("Your session has ended. Sign in again before editing your profile.");
            return;
        }

        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        String email = emailField.getText() == null ? ""
                : emailField.getText().trim().toLowerCase(Locale.ROOT);
        if (!username.matches("[A-Za-z0-9._-]{3,32}")) {
            showError("Username must be 3–32 letters, numbers, dots, underscores or hyphens.");
            return;
        }
        if (!email.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            showError("Enter a valid e-mail address.");
            return;
        }

        try {
            if (!username.equals(user.username()) && AuthDao.isUsernameTaken(username)) {
                showError("That username is already in use.");
                return;
            }
            boolean emailChanged = !email.equalsIgnoreCase(user.email());
            if (emailChanged && AuthDao.isEmailTaken(email)) {
                showError("That e-mail address is already in use.");
                return;
            }
            if (emailChanged
                    && !EmailVerificationController.show(user, "email_verify", email, false)) {
                return;
            }
            if (!AuthDao.updateProfile(user.id(), username, email, emailChanged)) {
                showError("Your profile could not be updated.");
                return;
            }

            Session.signIn(new User(user.id(), username, email, user.status(), user.role(),
                    user.level(), user.totalExp(), user.twoFactorEnabled()));
            close();
        } catch (SQLIntegrityConstraintViolationException e) {
            showError("That username or e-mail address is already in use.");
        } catch (Exception e) {
            String message = e.getMessage();
            showError(message == null || message.isBlank()
                    ? "Could not save your profile. Please try again." : message);
        }
    }

    @FXML
    void onCancel() {
        close();
    }

    private void showError(String message) {
        errorLabel.setText(message);
    }

    private static String value(String text) {
        return text == null || text.isBlank() ? "—" : text;
    }

    private void close() {
        if (stage != null) stage.close();
    }
}
