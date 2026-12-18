package MainApp.admin.controller;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.animation.Transition;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import MainApp.util.AuthLogout;
import MainApp.util.Icons;
import MainApp.util.Navigator;
import MainApp.admin.dao.LogDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.Animations;
import MainApp.admin.model.AdminUser;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.ThemeManager;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

/** Owns the shell: sidebar navigation, top bar, profile, notifications and logout. */
public class AdminShellController implements Initializable {

    /** Rail width when the sidebar is open and when it is collapsed to icons. */
    private static final double SIDEBAR_EXPANDED = 232;
    private static final double SIDEBAR_COLLAPSED = 65;
    private static final Duration SIDEBAR_SLIDE = Duration.millis(200);

    /** Glyph shown next to each sidebar entry. */
    private static final Map<String, Feather> NAV_ICONS = Map.of(
            "dashboard", Feather.HOME,
            "users", Feather.USERS,
            "assets", Feather.PACKAGE,
            "reports", Feather.FLAG,
            "logs", Feather.LIST);

    @FXML private javafx.scene.layout.BorderPane adminContent;
    @FXML private StackPane modalOverlay;
    @FXML private StackPane contentPane;
    @FXML private Label pageTitle;
    @FXML private Label topAdminName;
    @FXML private Button notificationsButton;
    @FXML private Button settingsButton;
    @FXML private Button accountButton;

    @FXML private VBox sidebar;
    @FXML private VBox brandBox;
    @FXML private Button sidebarToggle;
    @FXML private Button navDashboard;
    @FXML private Button navUsers;
    @FXML private Button navAssets;
    @FXML private Button navReports;
    @FXML private Button navLogs;
    @FXML private Button logoutButton;

    /** A sidebar entry and the caption that fades out when the rail closes. */
    private record NavEntry(Button button, Label label) {
    }

    /** 0 = expanded, 1 = collapsed; animated so the rail slides in and out. */
    private final DoubleProperty sidebarProgress = new SimpleDoubleProperty(0);
    private final List<NavEntry> navEntries = new ArrayList<>();
    private final Map<String, Button> navButtons = new LinkedHashMap<>();
    private Timeline sidebarAnimation;
    private boolean sidebarCollapsed;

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

        navButtons.put("dashboard", navDashboard);
        navButtons.put("users", navUsers);
        navButtons.put("assets", navAssets);
        navButtons.put("reports", navReports);
        navButtons.put("logs", navLogs);
        navButtons.forEach((page, button) -> registerNavEntry(button));
        registerNavEntry(logoutButton);
        applyShellIcons();

        if (sidebar != null) {
            // The rail may be narrower than the icon captions while they fade.
            sidebar.setMinWidth(0);
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(sidebar.widthProperty());
            clip.heightProperty().bind(sidebar.heightProperty());
            sidebar.setClip(clip);
            sidebarProgress.addListener((observable, before, after) ->
                    applySidebarProgress(after.doubleValue()));
            applySidebarProgress(0);
            updateToggle(false);
        }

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
            case "reports" -> "ReportManagement.fxml";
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
            setActiveNav(page);
            pageTransition = Animations.fadeInUp(view);
            if (pageTitle != null) {
                pageTitle.setText(switch (page) {
                    case "users" -> "User Management";
                    case "assets" -> "Asset Management";
                    case "reports" -> "Report Management";
                    case "logs" -> "Activity Logs";
                    default -> "Dashboard";
                });
            }
        } catch (IOException e) {
            showError("Could not open " + file + ": " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Sidebar
    // ------------------------------------------------------------------

    @FXML
    void toggleSidebar() {
        boolean collapse = !sidebarCollapsed;
        sidebarCollapsed = collapse;
        if (sidebarAnimation != null) {
            sidebarAnimation.stop();
        }
        updateToggle(collapse);
        sidebarAnimation = new Timeline(new KeyFrame(SIDEBAR_SLIDE,
                new KeyValue(sidebarProgress, collapse ? 1 : 0, Interpolator.EASE_BOTH)));
        sidebarAnimation.setOnFinished(event -> {
            if (brandBox != null) {
                brandBox.setVisible(!collapse);
            }
            updateNavTooltips();
        });
        sidebarAnimation.play();
    }

    /** Slides the rail between its open and icon-only widths. */
    private void applySidebarProgress(double progress) {
        if (sidebar == null) {
            return;
        }
        sidebar.setPrefWidth(
                SIDEBAR_EXPANDED + (SIDEBAR_COLLAPSED - SIDEBAR_EXPANDED) * progress);
        if (brandBox != null) {
            brandBox.setOpacity(1 - progress);
            if (progress < 0.999) {
                brandBox.setVisible(true);
            }
        }
        for (NavEntry entry : navEntries) {
            entry.label().setOpacity(1 - progress);
        }
    }

    private void registerNavEntry(Button button) {
        if (button == null || !(button.getGraphic() instanceof HBox item)) {
            return;
        }
        for (Node node : item.getChildren()) {
            if (node instanceof Label label) {
                navEntries.add(new NavEntry(button, label));
                return;
            }
        }
    }

    /** Fills the sidebar/top bar glyph slots declared empty in the FXML. */
    private void applyShellIcons() {
        navButtons.forEach((page, button) -> setNavIcon(button, NAV_ICONS.get(page), 17));
        setNavIcon(logoutButton, Feather.LOG_OUT, 17);
        Icons.on(notificationsButton, Feather.BELL, 16);
        Icons.on(settingsButton, Feather.SETTINGS, 16);
        Icons.on(accountButton, Feather.USER, 16);
    }

    private static void setNavIcon(Button button, Feather feather, int size) {
        if (feather == null || button == null
                || !(button.getGraphic() instanceof HBox item)
                || item.getChildren().isEmpty()
                || !(item.getChildren().get(0) instanceof StackPane slot)) {
            return;
        }
        slot.getChildren().setAll(Icons.of(feather, size));
    }

    private void updateToggle(boolean collapseTarget) {
        if (sidebarToggle == null) {
            return;
        }
        sidebarToggle.setGraphic(Icons.of(collapseTarget
                ? Feather.CHEVRON_RIGHT : Feather.CHEVRON_LEFT, 16));
        sidebarToggle.setTooltip(new Tooltip(
                collapseTarget ? "Expand sidebar" : "Collapse sidebar"));
    }

    private void updateNavTooltips() {
        for (NavEntry entry : navEntries) {
            entry.button().setTooltip(sidebarCollapsed
                    ? new Tooltip(entry.label().getText()) : null);
        }
    }

    private void setActiveNav(String page) {
        navButtons.forEach((key, button) -> {
            if (button == null) {
                return;
            }
            button.getStyleClass().remove("nav-button-active");
            if (key.equals(page)) {
                button.getStyleClass().add("nav-button-active");
            }
        });
    }

    @FXML void goDashboard() { navigate("dashboard"); }    @FXML void goUsers() { navigate("users"); }
    @FXML void goAssets() { navigate("assets"); }
    @FXML void goReports() { navigate("reports"); }
    @FXML void goLogs() { navigate("logs"); }

    // ------------------------------------------------------------------
    // Top bar
    // ------------------------------------------------------------------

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
            loader.<NotificationPopupController>getController().init(() -> {
                notificationPopover.hide();
                navigate("reports");
            });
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
            openDialog("ProfileDialog.fxml", "Profile settings", 560, 700);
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
                region.setPrefSize(600, 600);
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
