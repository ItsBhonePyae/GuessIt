package MainApp.controller;

import MainApp.model.User;
import javafx.fxml.FXMLLoader;

/** Opens the login-styled new-password form after reset OTP verification. */
final class PasswordResetDialog {

    private PasswordResetDialog() {
    }

    static boolean show(User user) {
        FXMLLoader loader = AccountModalDialog.show(
                "PasswordReset.fxml", "Set new password", 620, 560,
                (fxml, stage) -> fxml.<PasswordResetController>getController().init(user, stage));
        return loader.<PasswordResetController>getController().isSaved();
    }
}
