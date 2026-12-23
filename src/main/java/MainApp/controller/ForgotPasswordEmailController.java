package MainApp.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

/** Validates the email supplied for password recovery. */
public class ForgotPasswordEmailController {

    @FXML private TextField emailField;
    @FXML private Label statusLabel;

    private Stage stage;
    private String email;

    void init(Stage owner) {
        stage = owner;
        stage.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> emailField.requestFocus());
    }

    String getEmail() {
        return email;
    }

    @FXML
    void onContinue() {
        String value = emailField.getText() == null ? "" : emailField.getText().trim();
        if (!value.matches("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            statusLabel.setText("Enter a valid email address to continue.");
            emailField.requestFocus();
            return;
        }
        email = value;
        stage.close();
    }

    @FXML
    void onCancel() {
        stage.close();
    }
}
