package MainApp.admin.controller;

import MainApp.admin.dao.UserDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminSession;
import MainApp.util.Icons;
import MainApp.util.PasswordPolicy;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import org.kordamp.ikonli.feather.Feather;

import java.sql.SQLException;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Creates an administrator account from the User Management modal. */
public class AddAdminController {
    private static final Pattern USERNAME =
            Pattern.compile("[A-Za-z0-9._-]{3,32}");
    private static final Pattern EMAIL =
            Pattern.compile("[\\w.+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    @FXML private TextField nameField;
    @FXML private TextField emailField;
    @FXML private PasswordField passwordField;
    @FXML private PasswordField confirmPasswordField;
    @FXML private Label errorLabel;
    @FXML private Button createButton;
    @FXML private Button closeButton;

    private Consumer<String> onCreated;
    private boolean saving;

    public void initialize() {
        Icons.on(closeButton, Feather.X, 16);
    }

    public void init(Consumer<String> onCreated) {
        this.onCreated = onCreated;
    }

    @FXML
    void createAdmin() {
        errorLabel.setText("");
        String username = nameField.getText() == null ? "" : nameField.getText().trim();
        String email = emailField.getText() == null ? ""
                : emailField.getText().trim().toLowerCase(Locale.ROOT);
        String password = passwordField.getText();
        String confirmation = confirmPasswordField.getText();

        if (!USERNAME.matcher(username).matches()) {
            showError("Enter a username with 3–32 letters, numbers, periods, underscores, or hyphens.");
            nameField.requestFocus();
            return;
        }
        if (!EMAIL.matcher(email).matches()) {
            showError("Enter a valid email address.");
            emailField.requestFocus();
            return;
        }
        if (!PasswordPolicy.isValid(password)) {
            showError(PasswordPolicy.requirements());
            passwordField.requestFocus();
            return;
        }
        if (!password.equals(confirmation)) {
            showError("The passwords do not match.");
            confirmPasswordField.requestFocus();
            return;
        }

        saving = true;
        createButton.setDisable(true);
        createButton.setText("Creating…");
        Task<Boolean> task = new Task<>() {
            @Override
            protected Boolean call() throws SQLException {
                return UserDao.create(username, email, password, "admin", AdminSession.id());
            }
        };
        task.setOnSucceeded(event -> {
            if (task.getValue()) {
                AdminModalHost.hide();
                if (onCreated != null) {
                    onCreated.accept(username);
                }
            } else {
                finishWithError("The admin account could not be created.");
            }
        });
        task.setOnFailed(event ->
                finishWithError("Could not create admin: " + rootMessage(task.getException())));
        Thread worker = new Thread(task, "create-admin-account");
        worker.setDaemon(true);
        worker.start();
    }

    @FXML
    void close() {
        if (!saving) {
            AdminModalHost.hide();
        }
    }

    private void finishWithError(String message) {
        saving = false;
        createButton.setDisable(false);
        createButton.setText("Create admin");
        showError(message);
    }

    private void showError(String message) {
        errorLabel.setText(message);
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root != null && root.getCause() != null) {
            root = root.getCause();
        }
        return root == null || root.getMessage() == null
                ? "Unknown error." : root.getMessage();
    }
}
