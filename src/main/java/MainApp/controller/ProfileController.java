package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.dao.AvatarDao;
import MainApp.model.AvatarOption;
import MainApp.model.User;
import MainApp.util.AuthLogout;
import MainApp.util.Icons;
import MainApp.util.Navigator;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Locale;

/** Profile fields and account settings backed by the existing user tables. */
public class ProfileController {

    @FXML private Label avatarLetter;
    @FXML private StackPane avatarPreview;
    @FXML private VBox avatarHost;
    @FXML private Label statusLabel;
    @FXML private Label roleLabel;
    @FXML private Label levelLabel;
    @FXML private Label expLabel;
    @FXML private Label errorLabel;
    @FXML private TextField usernameField;
    @FXML private TextField emailField;
    @FXML private Button logoutButton;

    private Stage stage;
    private AvatarPicker avatarPicker;
    private int selectedAvatarId;

    @FXML
    void initialize() {
        emailField.setEditable(false);
        emailField.setFocusTraversable(false);
        Icons.on(logoutButton, Feather.LOG_OUT, 13);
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
        setUpAvatars(user.id());
    }

    private void setUpAvatars(int userId) {
        avatarPicker = new AvatarPicker(userId, false);
        avatarHost.getChildren().add(avatarPicker);
        try {
            selectedAvatarId = AvatarDao.userAvatarId(userId);
        } catch (Exception e) {
            selectedAvatarId = 0;
        }
        avatarPicker.setSelectedId(selectedAvatarId);
        avatarPicker.setOnChange(this::selectAvatar);
        showAvatar(selectedAvatarId);
    }

    private void selectAvatar(int avatarId) {
        selectedAvatarId = avatarId;
        showAvatar(avatarId);
    }

    private void showAvatar(int avatarId) {
        avatarPreview.getChildren().removeIf(ImageView.class::isInstance);
        String file = null;
        try {
            AvatarOption option = AvatarDao.find(avatarId);
            file = option == null ? null : option.file();
        } catch (Exception ignored) {
            // The letter placeholder stays when the avatar cannot be read.
        }
        ImageView view = AvatarPicker.preview(file, 58);
        if (view.getImage() == null) {
            avatarLetter.setVisible(true);
            return;
        }
        avatarLetter.setVisible(false);
        avatarPreview.getChildren().add(0, view);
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
        if (!username.matches("[A-Za-z0-9._-]{3,32}")) {
            showError("Username must be 3–32 letters, numbers, dots, underscores or hyphens.");
            return;
        }

        try {
            if (!username.equals(user.username()) && AuthDao.isUsernameTaken(username)) {
                showError("That username is already in use.");
                return;
            }
            if (!AuthDao.updateProfile(user.id(), username)) {
                showError("Your profile could not be updated.");
                return;
            }
            if (selectedAvatarId > 0) {
                AvatarDao.setUserAvatar(user.id(), selectedAvatarId);
            }

            Session.signIn(new User(user.id(), username, user.email(), user.status(), user.role(),
                    user.level(), user.totalExp(), user.twoFactorEnabled()));
            close();
            Toast.success(Navigator.stage(), "Profile saved");
        } catch (SQLIntegrityConstraintViolationException e) {
            showError("That username is already in use.");
            Toast.error(usernameField, "That username is already in use.");
        } catch (Exception e) {
            String message = e.getMessage();
            String error = message == null || message.isBlank()
                    ? "Could not save your profile. Please try again." : message;
            showError(error);
            Toast.error(usernameField, error);
        }
    }

    @FXML
    void onLogout() {
        boolean signedIn = Session.signedIn();
        close();
        // Let the modal window finish closing before swapping the owner page.
        javafx.application.Platform.runLater(() -> {
            if (signedIn) {
                AuthLogout.run();
            }
            Navigator.clear("menu");
            Navigator.clear("cards");
            Navigator.clear("movie");
            Navigator.clear("song");
            Navigator.clear("admin");
            Navigator.go("login");
        });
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
