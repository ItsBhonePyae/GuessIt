package MainApp.admin.controller;

import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.animation.Transition;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import MainApp.util.AuthLogout;
import MainApp.util.Navigator;
import MainApp.admin.dao.LogDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.Animations;
import MainApp.admin.model.AdminUser;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.ThemeManager;

import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.ResourceBundle;

/** Owns the shell: sidebar navigation, top bar, profile, notifications and logout. */
public class AdminShellController implements Initializable {

    @FXML private javafx.scene.layout.BorderPane adminContent;
    @FXML private StackPane modalOverlay;
    @FXML private StackPane contentPane;
    @FXML private Label pageTitle;
    @FXML private Label topAdminName;
    @FXML private TextField globalSearch;
    @FXML private Button notificationsButton;
    @FXML private Button accountButton;

    private String currentPage = "dashboard";
    private final Map<String, Parent> pageCache = new HashMap<>();
    private final Map<String, AdminPage> pageControllers = new HashMap<>();
    private Transition pageTransition;
    private final Popup notificationPopover = createPopover();
    private final Popup accountPopover = createPopover();

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        AdminModalHost.attach(modalOverlay, adminContent);
        AdminSession.setNavigator(this::navigate);
        AdminUser admin = AdminSession.get();
        if (topAdminName != null) {
            topAdminName.setText(admin == null ? "Admin" : admin.username());
        }
        navigate("dashboard");
    }

    /** Loads a page once, then reuses it and refreshes its data on later visits. */
    public void navigate(String page) {
        String file = switch (page) {
            case "users" -> "UserManagement.fxml";
            case "assets" -> "AssetManagement.fxml";
            case "logs" -> "Logs.fxml";
            default -> {
                page = "dashboard";
                yield "Dashboard.fxml";
            }
        };
        try {
            Parent view = pageCache.get(page);
            if (view == null) {
                FXMLLoader loader = new FXMLLoader(
                        getClass().getResource("/fxml/MainApp/" + file));
                view = loader.load();
                pageCache.put(page, view);
                if (loader.getController() instanceof AdminPage adminPage) {
                    pageControllers.put(page, adminPage);
                }
            } else {
                AdminPage adminPage = pageControllers.get(page);
                if (adminPage != null) {
                    adminPage.refresh();
                }
            }

            if (pageTransition != null) {
                pageTransition.stop();
            }
            contentPane.getChildren().setAll(view);
            currentPage = page;
            pageTransition = Animations.fadeInUp(view);
            if (pageTitle != null) {
                pageTitle.setText(switch (page) {
                    case "users" -> "User Management";
                    case "assets" -> "Asset Management";
                    case "logs" -> "Activity Logs";
                    default -> "Dashboard";
                });
            }
        } catch (IOException e) {
            showError("Could not open " + file + ": " + e.getMessage());
        }
    }

    @FXML void goDashboard() { navigate("dashboard"); }
    @FXML void goUsers() { navigate("users"); }
    @FXML void goAssets() { navigate("assets"); }
    @FXML void goLogs() { navigate("logs"); }

    @FXML
    void globalSearch(ActionEvent event) {
        AdminSession.setPendingSearch(globalSearch.getText());
        navigate("users");
    }

    @FXML
    void showNotifications() {
        if (notificationPopover.isShowing()) {
            notificationPopover.hide();
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/MainApp/NotificationsPopup.fxml"));
            Parent root = loader.load();
            ThemeManager.apply(root);
            notificationPopover.getContent().setAll(root);
            showPopover(notificationPopover, notificationsButton, 380);
        } catch (IOException e) {
            showError("Could not open notifications: " + e.getMessage());
        }
    }

    @FXML
    void showAccount() {
        if (accountPopover.isShowing()) {
            accountPopover.hide();
            return;
        }
        AdminUser admin = AdminSession.get();
        if (admin == null) {
            return;
        }

        String username = admin.username() == null ? "" : admin.username();
        Label avatarLetter = new Label(username.isBlank() ? "A"
                : username.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
        StackPane avatar = new StackPane(avatarLetter);
        avatar.getStyleClass().add("admin-account-avatar");
        avatarLetter.getStyleClass().add("admin-account-avatar-letter");
        avatar.setMinSize(48, 48);
        avatar.setPrefSize(48, 48);
        avatar.setMaxSize(48, 48);

        Label name = new Label(username.isBlank() ? "Admin" : username);
        name.getStyleClass().add("admin-account-name");
        Label email = new Label(admin.email());
        email.getStyleClass().add("admin-account-email");
        VBox identity = new VBox(4, name, email);
        HBox header = new HBox(12, avatar, identity);
        header.setAlignment(Pos.CENTER_LEFT);

        Button editProfile = new Button("Edit profile");
        editProfile.getStyleClass().add("admin-account-action");
        editProfile.setMaxWidth(Double.MAX_VALUE);
        editProfile.setOnAction(event -> {
            accountPopover.hide();
            openDialog("ProfileDialog.fxml", "Profile settings", 520, 540);
        });

        VBox content = new VBox(16, header, editProfile);
        content.setPadding(new Insets(16));
        content.getStyleClass().add("admin-account-popover");
        content.setPrefWidth(290);
        ThemeManager.apply(content);
        accountPopover.getContent().setAll(content);
        showPopover(accountPopover, accountButton, 290);
    }

    @FXML
    void showSettings(ActionEvent event) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/MainApp/AdminSettingsDialog.fxml"));
            Parent root = loader.load();
            if (root instanceof javafx.scene.layout.Region region) {
                region.setPrefSize(520, 430);
            }
            loader.<AdminSettingsController>getController().init(
                    contentPane.getScene(), () -> navigate(currentPage), this::logout);
            AdminModalHost.show(root);
            Animations.fadeInUp(root);
        } catch (IOException | RuntimeException e) {
            showError("Could not open admin settings: " + e.getMessage());
        }
    }

    @FXML
    void logout() {
        try {
            LogDao.insert(AdminSession.id(), "logout", "session", "Admin console closed");
        } catch (Exception ignored) {
            // Logging must never block logout.
        }
        AuthLogout.run();
        Navigator.clear("admin");
        Navigator.go("login");
    }

    private void openDialog(String file, String title, double width, double height) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/MainApp/" + file));
            Parent root = loader.load();
            if (root instanceof javafx.scene.layout.Region region) {
                region.setPrefSize(width, height);
            }
            loader.<ProfileDialogController>getController().init(this::refreshAdminLabel);
            AdminModalHost.show(root);
            Animations.fadeInUp(root);
        } catch (IOException | RuntimeException e) {
            showError("Could not open " + title + ": " + e.getMessage());
        }
    }

    private void refreshAdminLabel() {
        AdminUser admin = AdminSession.get();
        if (topAdminName != null && admin != null) {
            topAdminName.setText(admin.username());
        }
    }

    private static Popup createPopover() {
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);
        return popup;
    }

    private static void showPopover(Popup popup, Node anchor, double width) {
        if (anchor == null || anchor.getScene() == null) {
            return;
        }
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds != null) {
            popup.show(anchor, bounds.getMaxX() - width, bounds.getMaxY() + 8);
        }
    }

    private static void showError(String message) {
        AdminModalHost.showMessage("Admin error", message);
    }
}
