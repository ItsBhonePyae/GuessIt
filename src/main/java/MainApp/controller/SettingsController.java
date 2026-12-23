package MainApp.controller;

import MainApp.dao.AuthDao;
import MainApp.model.User;
import MainApp.util.Navigator;
import MainApp.util.PlayerTheme;
import MainApp.util.Session;
import MainApp.util.SoundSettings;
import MainApp.util.Toast;
import MainApp.util.TrailerBackground;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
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
    @FXML private ToggleButton soundToggle;
    @FXML private HBox volumeBars;
    @FXML private Label volumeValue;
    @FXML private HBox themeChoices;
    @FXML private VBox settingsRoot;

    private Stage stage;
    private boolean twoFactorEnabled;
    private String pendingThemeId;
    private boolean soundEnabled;
    private int soundVolume;
    private static final int VOLUME_SEGMENTS = 28;
    private final List<Region> volumeSegments = new ArrayList<>();
    private final List<Button> themeButtons = new ArrayList<>();

    @FXML
    void initialize() {
        buildThemes();
        User user = Session.user();
        if (user == null) {
            twoFactorToggle.setDisable(true);
            soundToggle.setDisable(true);
            volumeBars.setDisable(true);
            errorLabel.setText("Sign in to manage account settings.");
            return;
        }

        accountEmail.setText(user.email());
        setUpSound(user.id());
        try {
            twoFactorEnabled = AuthDao.twoFactorEnabled(user.id());
            showTwoFactorState();
        } catch (Exception e) {
            twoFactorToggle.setDisable(true);
            showError(e);
        }
    }

    private void setUpSound(int userId) {
        soundEnabled = SoundSettings.isEnabled(userId);
        soundVolume = SoundSettings.volume(userId);
        soundToggle.setSelected(soundEnabled);
        buildVolumeBars();
        showSoundState();
    }

    /** Small vertical bars; the glowing lime ones show the volume. */
    private void buildVolumeBars() {
        volumeBars.getChildren().clear();
        volumeSegments.clear();
        for (int i = 0; i < VOLUME_SEGMENTS; i++) {
            Region segment = new Region();
            segment.getStyleClass().add("volume-segment");
            segment.setMinHeight(16);
            segment.setPrefHeight(16);
            segment.setMaxHeight(16);
            segment.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(segment, Priority.ALWAYS);
            volumeSegments.add(segment);
            volumeBars.getChildren().add(segment);
        }
        volumeBars.setOnMousePressed(event -> setVolumeFromX(event.getX()));
        volumeBars.setOnMouseDragged(event -> setVolumeFromX(event.getX()));
    }

    private void setVolumeFromX(double x) {
        double width = volumeBars.getWidth();
        if (width <= 0) {
            return;
        }
        if (!soundEnabled) {
            soundEnabled = true;
            soundToggle.setSelected(true);
        }
        soundVolume = (int) Math.round(Math.max(0, Math.min(1, x / width)) * 100);
        showSoundState();
        previewSound();
    }

    private void showSoundState() {
        soundToggle.setText(soundEnabled ? "ON" : "OFF");
        volumeValue.setText(soundVolume + "%");
        int filled = (int) Math.round(soundVolume / 100.0 * VOLUME_SEGMENTS);
        for (int i = 0; i < volumeSegments.size(); i++) {
            Region segment = volumeSegments.get(i);
            segment.getStyleClass().remove("volume-segment-filled");
            if (i < filled) {
                segment.getStyleClass().add("volume-segment-filled");
            }
        }
        volumeBars.getStyleClass().remove("volume-bars-muted");
        if (!soundEnabled) {
            volumeBars.getStyleClass().add("volume-bars-muted");
        }
    }

    /** Plays the pending volume without saving it. */
    private void previewSound() {
        TrailerBackground.previewVolume(soundEnabled ? soundVolume : 0);
    }

    @FXML
    void onToggleSound() {
        soundEnabled = soundToggle.isSelected();
        showSoundState();
        previewSound();
    }

    void setStage(Stage value) {
        stage = value;
    }

    /** Compact colour box; picking it previews the theme live. */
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
        // Closing without saving drops the theme and sound previews.
        if (pendingThemeId != null
                && !pendingThemeId.equals(PlayerTheme.current().id())) {
            PlayerTheme.preview(PlayerTheme.current().id());
        }
        TrailerBackground.applySettings();
        if (stage != null) stage.close();
    }

    /** Applies the picked theme and sound settings when the player saves. */
    @FXML
    void onSave() {
        String current = PlayerTheme.current().id();
        if (pendingThemeId != null && !pendingThemeId.equals(current)) {
            PlayerTheme.select(pendingThemeId);
            Toast.show(Navigator.stage(), "Theme saved",
                    Toast.Kind.SUCCESS, Feather.CHECK);
        }
        User user = Session.user();
        if (user != null) {
            SoundSettings.setEnabled(user.id(), soundEnabled);
            SoundSettings.setVolume(user.id(), soundVolume);
        }
        TrailerBackground.applySettings();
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
