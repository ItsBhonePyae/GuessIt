package MainApp.controller;

import MainApp.model.User;
import MainApp.util.Navigator;
import MainApp.util.ModalPositioning;
import MainApp.util.Session;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

/** Landing menu with account and settings, both backed by real user_tbl fields. */
public class MainMenuController {

    @FXML private Button btnAccount;
    @FXML private Button btnSetting;
    @FXML private Label lblFooterInfo;

    @FXML
    void initialize() {
        btnAccount.setText("Account");
        btnSetting.setVisible(Session.signedIn());
        lblFooterInfo.setText("©2026 GuessIt");
    }

    @FXML
    void goToGameSelection(ActionEvent event) {
        Navigator.clear("cards");
        Navigator.go("cards");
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

        StackPane avatar = new StackPane(new Label(
                user.username().substring(0, 1).toUpperCase(java.util.Locale.ROOT)));
        avatar.getStyleClass().add("account-avatar");
        avatar.setMinSize(48, 48);
        avatar.setPrefSize(48, 48);
        avatar.setMaxSize(48, 48);
        avatar.getChildren().get(0).getStyleClass().add("account-avatar-letter");

        Label name = new Label(user.username());
        name.getStyleClass().add("account-popover-name");
        Label email = new Label(user.email());
        email.getStyleClass().add("account-popover-email");
        VBox identity = new VBox(4, name, email);
        identity.setAlignment(Pos.CENTER_LEFT);
        HBox header = new HBox(12, avatar, identity);
        header.setAlignment(Pos.CENTER_LEFT);

        Button editProfile = new Button("Edit profile");
        editProfile.getStyleClass().add("account-popover-action");
        editProfile.setMaxWidth(Double.MAX_VALUE);
        editProfile.setOnAction(action -> {
            accountPopover.hide();
            ProfileDialog.show();
        });

        VBox content = new VBox(16, header, editProfile);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("account-popover");
        content.setPrefWidth(280);
        content.getStylesheets().setAll(MainMenuController.class
                .getResource("/fxml/MainApp/AppTheme.css").toExternalForm());

        accountPopover.getContent().setAll(content);
        Bounds bounds = btnAccount.localToScreen(btnAccount.getBoundsInLocal());
        if (bounds != null) {
            accountPopover.show(btnAccount, bounds.getMaxX() - 280, bounds.getMaxY() + 8);
        }
    }

    private static void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }

    private final Popup accountPopover = new Popup();

    {
        accountPopover.setAutoHide(true);
        accountPopover.setAutoFix(true);
        accountPopover.setHideOnEscape(true);
    }
}
