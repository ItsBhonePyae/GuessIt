package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Navigator;
import MainApp.util.PlayerTheme;
import MainApp.util.Session;
import MainApp.util.Toast;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.kordamp.ikonli.feather.Feather;

import java.util.ArrayList;
import java.util.List;

/** Settings controls that persist to supported account database fields. */
public class SettingsController {

    @FXML private Label accountEmail;
    @FXML private Label statusLabel;
    @FXML private Label errorLabel;
    @FXML private ToggleButton twoFactorToggle;
    @FXML private HBox themeChoices;
    @FXML private VBox settingsRoot;

    private Stage stage;
    private boolean twoFactorEnabled;
    private String pendingThemeId;
    private final List<Button> themeButtons = new ArrayList<>();

    @FXML
    void initialize() {
        buildThemes();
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

    /** Four compact colour boxes; picking one repaints every open player window. */
    private void buildThemes() {
        if (themeChoices == null) {
            return;
        }
        themeChoices.getChildren().clear();
        themeButtons.clear();
        pendingThemeId = PlayerTheme.current().id();
        for (PlayerTheme.Option option : PlayerTheme.options()) {
            HBox colors = new HBox();
            colors.setAlignment(javafx.geometry.Pos.CENTER);
            for (String color : List.of(option.background(), option.primary(),
                    option.secondary())) {
                Region part = new Region();
                part.setMinSize(24, 30);
                part.setPrefSize(24, 30);
                part.setStyle("-fx-background-color: " + color + ";");
                colors.getChildren().add(part);
            }
            Label name = new Label(option.name());
            name.getStyleClass().add("theme-box-name");
            VBox graphic = new VBox(5, colors, name);
            graphic.setAlignment(javafx.geometry.Pos.CENTER);

            Button button = new Button();
            button.setGraphic(graphic);
            button.getStyleClass().add("theme-box");
            button.setUserData(option.id());
            button.setPrefSize(108, 68);
            button.setMinSize(108, 68);
            button.setOnAction(event -> {
                // Live preview; Save writes the choice.
                PlayerTheme.preview(option.id());
                pendingThemeId = option.id();
                refreshThemeSelection();
            });
            themeButtons.add(button);
            themeChoices.getChildren().add(button);
        }
        refreshThemeSelection();
    }

    private void refreshThemeSelection() {
        for (Button button : themeButtons) {
            button.getStyleClass().remove("theme-box-selected");
            if (pendingThemeId != null && pendingThemeId.equals(button.getUserData())) {
                button.getStyleClass().add("theme-box-selected");
            }
        }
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
            Toast.show(Navigator.stage(),
                    twoFactorEnabled ? "Two-factor authentication enabled"
                            : "Two-factor authentication disabled",
                    Toast.Kind.SUCCESS,
                    twoFactorEnabled ? Feather.LOCK : Feather.UNLOCK);
        } catch (Exception e) {
            twoFactorToggle.setSelected(twoFactorEnabled);
            showError(e);
            Toast.show(Navigator.stage(), "Could not update this setting", Toast.Kind.ERROR);
        }
    }

    @FXML
    void onClose() {
        // Closing without saving drops the preview.
        if (pendingThemeId != null
                && !pendingThemeId.equals(PlayerTheme.current().id())) {
            PlayerTheme.preview(PlayerTheme.current().id());
        }
        if (stage != null) stage.close();
    }

    /** Applies the picked theme only when the player saves. */
    @FXML
    void onSave() {
        String current = PlayerTheme.current().id();
        if (pendingThemeId != null && !pendingThemeId.equals(current)) {
            PlayerTheme.select(pendingThemeId);
            Toast.show(Navigator.stage(), "Theme saved",
                    Toast.Kind.SUCCESS, Feather.CHECK);
        }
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
