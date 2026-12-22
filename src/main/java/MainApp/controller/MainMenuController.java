package MainApp.controller;

import MainApp.model.User;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.Icons;
import MainApp.util.Levels;
import MainApp.util.Navigator;
import MainApp.util.PlayerNotifications;
import MainApp.util.PlayerTheme;
import MainApp.util.PosterSlideshow;
import MainApp.util.ModalPositioning;
import MainApp.util.NotificationPopover;
import MainApp.util.PageLifecycle;
import MainApp.util.Session;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.Node;
import javafx.scene.effect.GaussianBlur;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Landing menu with account and settings, both backed by real user_tbl fields. */
public class MainMenuController implements PageLifecycle {

    @FXML private Button btnNotifications;
    @FXML private Circle notificationDot;
    @FXML private Button btnAccount;
    @FXML private Button btnSetting;
    @FXML private Label lblFooterInfo;
    @FXML private ImageView brandLogo;
    @FXML private Button logoutButton;
    @FXML private StackPane posterStage;


    @FXML
    void initialize() {
        Branding.install(brandLogo);
        if (logoutButton != null) {
            logoutButton.setVisible(Session.signedIn());
            logoutButton.setManaged(Session.signedIn());
            Icons.on(logoutButton, Feather.LOG_OUT, 13);
        }
        btnAccount.setText("Account");
        btnSetting.setVisible(Session.signedIn());
        if (btnNotifications != null) {
            btnNotifications.setVisible(Session.signedIn());
            btnNotifications.setManaged(Session.signedIn());
        }
        updateNotificationDot();
        lblFooterInfo.setText("©2026 GuessIt");
        startPosterSlideshow();
    }

    private PosterSlideshow slideshow;

    private void startPosterSlideshow() {
        if (slideshow != null) {
            return;
        }
        slideshow = new PosterSlideshow(posterStage, "/assets/menu posters");
        slideshow.start();
    }

    @Override
    public void onPageShown() {
        startPosterSlideshow();
        updateNotificationDot();
    }

    @Override
    public void onPageHidden() {
        releasePageResources();
    }

    @Override
    public void dispose() {
        releasePageResources();
    }

    private void releasePageResources() {
        if (slideshow != null) {
            slideshow.dispose();
            slideshow = null;
        }
        if (posterStage != null) {
            posterStage.getChildren().clear();
        }
        accountPopover.hide();
        notificationPopover.hide();
        accountPopover.getContent().clear();
        notificationPopover.getContent().clear();
    }

    @FXML
    void goToGameSelection(ActionEvent event) {
        Navigator.clear("cards");
        Navigator.go("cards");
    }

    @FXML
    void logout(ActionEvent event) {
        if (!Session.signedIn()) {
            Navigator.go("login");
            return;
        }
        AuthLogout.run();
        Navigator.clear("menu");
        Navigator.clear("cards");
        Navigator.clear("movie");
        Navigator.clear("song");
        Navigator.go("login");
    }

    @FXML
    void viewProfile(ActionEvent event) {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        showAccountPopover();
    }

    @FXML
    void viewSetting(ActionEvent event) {
        User user = Session.user();
        if (user == null) {
            info("Sign in to manage account settings.");
            return;
        }
        SettingsDialog.show();
    }

    private void showAccountPopover() {
        if (accountPopover.isShowing()) {
            accountPopover.hide();
            return;
        }
        User user = Session.user();
        if (user == null) return;

        StackPane avatar = new StackPane();
        avatar.getStyleClass().add("account-avatar");
        avatar.setMinSize(48, 48);
        avatar.setPrefSize(48, 48);
        avatar.setMaxSize(48, 48);
        AvatarPicker.fillAccountAvatar(avatar, user.id(), user.username(),
                "account-avatar-letter", 48);

        Label name = new Label(user.username());
        name.getStyleClass().add("account-popover-name");
        Label email = new Label(user.email());
        email.getStyleClass().add("account-popover-email");
        VBox identity = new VBox(4, name, email);
        identity.setAlignment(Pos.CENTER_LEFT);
        HBox header = new HBox(12, avatar, identity);
        header.setAlignment(Pos.CENTER_LEFT);

        int level = Levels.levelFor(user.totalExp());
        long totalExp = Math.max(0, user.totalExp());
        long levelStart = Levels.levelStart(level);
        long nextLevel = Levels.nextLevelTotal(level);
        long intoLevel = Levels.expIntoLevel(totalExp, level);

        Label levelPill = new Label("LV " + level);
        levelPill.getStyleClass().add("account-level-pill");
        levelPill.setGraphic(Icons.of(Feather.AWARD, 12));
        levelPill.setGraphicTextGap(5);
        Label levelTitle = new Label("Level " + level);
        levelTitle.getStyleClass().add("account-level-title");
        Region levelSpacer = new Region();
        HBox.setHgrow(levelSpacer, Priority.ALWAYS);
        Label totalExpLabel = new Label(String.format(java.util.Locale.US,
                "%,d EXP", totalExp));
        totalExpLabel.getStyleClass().add("account-level-exp");
        HBox levelTop = new HBox(8, levelPill, levelTitle, levelSpacer, totalExpLabel);
        levelTop.setAlignment(Pos.CENTER_LEFT);

        ProgressBar levelBar = new ProgressBar(Levels.progress(totalExp, level));
        levelBar.setMaxWidth(Double.MAX_VALUE);
        levelBar.getStyleClass().add("account-level-bar");

        Label progressLabel = new Label(String.format(java.util.Locale.US,
                "%,d / %,d EXP", intoLevel, nextLevel - levelStart));
        progressLabel.getStyleClass().add("account-level-exp");
        Region progressSpacer = new Region();
        HBox.setHgrow(progressSpacer, Priority.ALWAYS);
        Label nextLabel = new Label("Next: Level " + (level + 1));
        nextLabel.getStyleClass().add("account-level-exp");
        HBox levelBottom = new HBox(8, progressLabel, progressSpacer, nextLabel);
        levelBottom.setAlignment(Pos.CENTER_LEFT);

        VBox levelCard = new VBox(8, levelTop, levelBar, levelBottom);
        levelCard.getStyleClass().add("account-level-card");

        Button editProfile = new Button("Edit profile");
        editProfile.getStyleClass().add("account-popover-action");
        editProfile.setMaxWidth(Double.MAX_VALUE);
        editProfile.setOnAction(action -> {
            accountPopover.hide();
            ProfileDialog.show();
        });

        VBox content = new VBox(14, header, levelCard, editProfile);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("account-popover");
        content.setPrefWidth(280);
        content.getStylesheets().setAll(MainMenuController.class
                .getResource("/fxml/MainApp/AppTheme.css").toExternalForm());
        // The popover is its own window, so it does not inherit the theme
        // tokens from the main scene; apply the current palette to it.
        PlayerTheme.apply(content);

        accountPopover.getContent().setAll(content);
        Bounds bounds = btnAccount.localToScreen(btnAccount.getBoundsInLocal());
        if (bounds != null) {
            accountPopover.show(btnAccount, bounds.getMaxX() - 280, bounds.getMaxY() + 8);
            // The popup's own scene root also picks up the .root background;
            // keep it transparent so only the rounded card is visible.
            if (content.getScene() != null) {
                content.getScene().setFill(javafx.scene.paint.Color.TRANSPARENT);
                Node popupRoot = content.getScene().getRoot();
                String style = popupRoot.getStyle() == null ? "" : popupRoot.getStyle();
                popupRoot.setStyle(style + " -fx-background-color: transparent;");
            }
        }
    }

    @FXML
    void viewNotifications(ActionEvent event) {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        String error = NotificationPopover.show(notificationPopover, btnNotifications,
                this::updateNotificationDot);
        if (error != null) {
            info("Could not open notifications: " + error);
        }
    }

    /** Shows the red dot on the bell while the player has unread notifications. */
    private void updateNotificationDot() {
        if (notificationDot == null) {
            return;
        }
        try {
            notificationDot.setVisible(PlayerNotifications.hasUnread());
        } catch (Exception e) {
            notificationDot.setVisible(false);
        }
    }

    private static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }

    private final Popup accountPopover = new Popup();
    private final Popup notificationPopover = NotificationPopover.newPopup();

    {
        accountPopover.setAutoHide(true);
        accountPopover.setAutoFix(true);
        accountPopover.setHideOnEscape(true);
    }
}
