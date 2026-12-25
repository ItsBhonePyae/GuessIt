package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Anim;
import MainApp.util.AppFonts;
import MainApp.util.AuthDialogs;
import MainApp.util.Branding;
import MainApp.util.FallingStars;
import MainApp.util.GoogleAuthService;
import MainApp.util.Navigator;
import MainApp.util.PasswordVisibility;
import MainApp.util.Session;
import MainApp.util.Toast;
import MainApp.util.TrailerBackground;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.concurrent.Task;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

/** Login page — logic ported from local_test_files/Login_Test. */
public class LoginController {

    @FXML private Label signInTab;
    @FXML private Label registerTab;
    @FXML private HBox identifierWrap;
    @FXML private TextField identifierField;
    @FXML private HBox passwordWrap;
    @FXML private PasswordField passwordField;
    @FXML private TextField passwordVisibleField;
    @FXML private Button passwordEye;
    @FXML private CheckBox rememberBox;
    @FXML private Button loginButton;
    @FXML private Button googleButton;
    @FXML private StackPane posterStage;
    @FXML private ImageView brandLogo;

    public void initialize() {
        AppFonts.load();
        Branding.install(brandLogo);
        PasswordVisibility.install(passwordField, passwordVisibleField, passwordEye, 16);
        focusRing(identifierWrap, identifierField);
        focusRing(passwordWrap, passwordField, passwordVisibleField);
        // Shared trailer backdrop: keeps running when the landing page takes over.
        TrailerBackground.attach(posterStage);
        // Golden stars fall behind the ticket card, above the dark scrim.
        if (posterStage.getParent() instanceof StackPane page) {
            FallingStars.install(page, 2);
        }
    }

    @FXML
    void handleLogin(ActionEvent event) {
        String identifier = identifierField.getText() == null
                ? "" : identifierField.getText().trim();
        String password = passwordField.getText() == null ? "" : passwordField.getText();
        if (identifier.isBlank()) {
            showError("Enter your e-mail or username.");
            Anim.pulse(identifierWrap);
            return;
        }
        if (password.isEmpty()) {
            showError("Enter your password.");
            Anim.pulse(passwordWrap);
            return;
        }
        try {
            User user = AuthDao.login(identifier, password);
            if (user == null) {
                showError("Wrong e-mail or password.");
                Anim.pulse(passwordWrap);
                return;
            }
            finishAuthentication(user, rememberBox.isSelected());
        } catch (Exception e) {
            showError(e.getMessage() == null
                    ? "Could not sign in. Please try again." : e.getMessage());
        }
    }

    @FXML
    void googleSignIn(ActionEvent event) {
        googleButton.setDisable(true);
        loginButton.setDisable(true);
        Toast.info(googleButton, "Opening Google sign-in in your browser…");
        Task<User> signIn = new Task<>() {
            @Override
            protected User call() throws Exception {
                return GoogleAuthService.signIn();
            }
        };
        signIn.setOnSucceeded(done -> {
            googleButton.setDisable(false);
            loginButton.setDisable(false);
            // A Google sign-in stays remembered on this device until logout,
            // regardless of the "Remember ticket" checkbox.
            rememberBox.setSelected(true);
            finishAuthentication(signIn.getValue(), true);
        });
        signIn.setOnFailed(failed -> {
            googleButton.setDisable(false);
            loginButton.setDisable(false);
            Throwable cause = signIn.getException();
            showError(cause == null || cause.getMessage() == null
                    ? "Google sign-in could not be completed." : cause.getMessage());
        });
        Thread worker = new Thread(signIn, "guessit-google-sign-in");
        worker.setDaemon(true);
        worker.start();
    }

    private void finishAuthentication(User pendingUser, boolean remember) {
        try {
            User user = pendingUser;
            if ("pending".equals(user.status())) {
                if (!EmailVerificationController.show(
                        user, "email_verify", user.email(), false)) {
                    showError("Verify your email to activate this account.");
                    return;
                }
                AuthDao.verifyEmail(user.id());
                user = new User(user.id(), user.username(), user.email(), "active",
                        user.role(), user.level(), user.totalExp(), user.twoFactorEnabled());
            }
            if (!"active".equals(user.status())) {
                showError("This account is not active.");
                return;
            }
            if (user.twoFactorEnabled()
                    && !EmailVerificationController.show(user, "two_factor")) {
                showError("Two-step verification is required to sign in.");
                return;
            }

            AuthDao.completeLogin(user);
            if (remember && !user.twoFactorEnabled()) {
                try {
                    AuthDao.saveRememberToken(user.id());
                } catch (Exception e) {
                    AuthDialogs.showError("Remember me",
                            "You are signed in, but this device could not be remembered.");
                }
            } else {
                AuthDao.revokeRememberToken();
            }
            Session.signIn(user);
            if (!Session.isAdmin() && GameHost.offerResume(user.id())) {
                return;
            }
            Navigator.clear("menu");
            Navigator.go(Session.isAdmin() ? "admin" : "menu");
        } catch (Exception e) {
            showError(e.getMessage() == null
                    ? "Could not complete sign-in. Please try again." : e.getMessage());
        }
    }

    @FXML
    void openRegister(MouseEvent event) {
        Navigator.go("register");
    }

    @FXML
    void forgotPassword(MouseEvent event) {
        String email = ForgotPasswordEmailDialog.show();
        if (email == null) {
            return;
        }
        email = email.trim().toLowerCase(java.util.Locale.ROOT);
        try {
            User account = AuthDao.activeAccount(email);
            if (account == null) {
                AuthDialogs.showInfo("Reset password",
                        "If an active account uses that email, a reset code will be sent.");
                return;
            }
            AuthDao.activity(account.id(), "password_reset_requested");
            if (!EmailVerificationController.show(account, "password_reset")) {
                return;
            }
            if (PasswordResetDialog.show(account)) {
                Toast.success(identifierField, "Password updated. You can sign in now.");
            }
        } catch (Exception e) {
            AuthDialogs.showError("Reset password", e.getMessage() == null
                    ? "Could not reset the password. Please try again." : e.getMessage());
        }
    }

    @FXML
    void guestPlay(ActionEvent event) {
        Session.asGuest();
        Navigator.clear("menu");
        Navigator.go("menu");
    }

    private void showError(String message) {
        Toast.error(identifierField, message);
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
