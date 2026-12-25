package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Anim;
import MainApp.util.AppFonts;
import MainApp.util.AuthDialogs;
import MainApp.util.Branding;
import MainApp.util.Navigator;
import MainApp.util.PasswordPolicy;
import MainApp.util.PasswordVisibility;
import MainApp.util.Toast;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;

import java.sql.SQLException;

/** Create-account page using the same ticket design as login. */
public class RegisterController {

    @FXML private Label signInTab;
    @FXML private Label registerTab;
    @FXML private HBox usernameWrap;
    @FXML private TextField usernameField;
    @FXML private HBox emailWrap;
    @FXML private TextField emailField;
    @FXML private HBox passwordWrap;
    @FXML private PasswordField passwordField;
    @FXML private TextField passwordVisibleField;
    @FXML private Button passwordEye;
    @FXML private HBox confirmWrap;
    @FXML private PasswordField confirmField;
    @FXML private TextField confirmVisibleField;
    @FXML private Button confirmEye;
    @FXML private Button createButton;
    @FXML private ImageView brandLogo;

    public void initialize() {
        AppFonts.load();
        Branding.install(brandLogo);
        PasswordVisibility.install(passwordField, passwordVisibleField, passwordEye, 16);
        PasswordVisibility.install(confirmField, confirmVisibleField, confirmEye, 16);
        focusRing(usernameWrap, usernameField);
        focusRing(emailWrap, emailField);
        focusRing(passwordWrap, passwordField, passwordVisibleField);
        focusRing(confirmWrap, confirmField, confirmVisibleField);
    }

    @FXML
    void openLogin(MouseEvent event) {
        Navigator.go("login");
    }

    @FXML
    void handleRegister(ActionEvent event) {
        String username = usernameField.getText() == null ? "" : usernameField.getText().trim();
        String email = emailField.getText() == null ? ""
                : emailField.getText().trim().toLowerCase(java.util.Locale.ROOT);
        String password = passwordField.getText() == null ? "" : passwordField.getText();
        String confirm = confirmField.getText() == null ? "" : confirmField.getText();

        if (!username.matches("[A-Za-z0-9._-]{3,32}")) {
            fail(usernameWrap, "Use 3–32 letters, numbers, dots, underscores or hyphens.");
            return;
        }
        if (!email.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            fail(emailWrap, "Enter a valid e-mail address.");
            return;
        }
        if (!PasswordPolicy.isValid(password)) {
            fail(passwordWrap, PasswordPolicy.requirements());
            return;
        }
        if (!password.equals(confirm)) {
            fail(confirmWrap, "Passwords do not match.");
            return;
        }
        try {
            if (AuthDao.isUsernameTaken(username)) {
                fail(usernameWrap, "That username is already taken.");
                return;
            }
            if (AuthDao.isEmailTaken(email)) {
                fail(emailWrap, "That e-mail is already registered.");
                return;
            }
            User account = AuthDao.register(username, email, password);
            createButton.setDisable(true);
            boolean verified = Navigator.showEmailVerification(account);
            if (verified) {
                AuthDialogs.showInfo("Registration", "Email verified. You can now sign in.");
            } else {
                AuthDialogs.showInfo("Registration",
                        "Your account is saved and waiting for email verification. "
                                + "You can sign in later to request another code.");
            }
            Navigator.go("login");
        } catch (Exception e) {
            createButton.setDisable(false);
            String message = e.getMessage();
            if (e instanceof SQLException sql && "23000".equals(sql.getSQLState())) {
                message = "That username or e-mail is already registered.";
            }
            fail(emailWrap, message == null
                    ? "Could not create the account. Please try again." : message);
        }
    }

    private void fail(HBox field, String message) {
        Toast.error(field, message);
        Anim.pulse(field);
    }

    private static void focusRing(HBox wrap, javafx.scene.Node... fields) {
        for (javafx.scene.Node field : fields) {
            field.focusedProperty().addListener((obs, was, focused) -> {
                boolean any = false;
                for (javafx.scene.Node candidate : fields) {
                    any |= candidate.isFocused();
                }
                wrap.getStyleClass().remove("field-focused");
                if (any) {
                    wrap.getStyleClass().add("field-focused");
                }
            });
        }
    }
}
