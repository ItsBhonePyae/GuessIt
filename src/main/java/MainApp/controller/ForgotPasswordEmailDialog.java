package MainApp.controller;

import javafx.fxml.FXMLLoader;

/** Collects the account email in a styled modal before starting reset verification. */
final class ForgotPasswordEmailDialog {

    private ForgotPasswordEmailDialog() {
    }

    static String show() {
        FXMLLoader loader = AccountModalDialog.show(
                "ForgotPasswordEmail.fxml", "Reset password", 520, 370,
                (fxml, stage) -> fxml.<ForgotPasswordEmailController>getController().init(stage));
        return loader.<ForgotPasswordEmailController>getController().getEmail();
    }
}
