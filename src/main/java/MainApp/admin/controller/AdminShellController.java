package MainApp.admin.controller;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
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
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import MainApp.controller.AvatarPicker;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.Icons;
import MainApp.util.Navigator;
import MainApp.util.PageLifecycle;
import MainApp.admin.dao.LogDao;
import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.AdminNotifications;
import MainApp.admin.util.Animations;
import MainApp.admin.model.AdminUser;
import MainApp.admin.util.AdminSession;
import MainApp.admin.util.ThemeManager;

import java.io.IOException;
import java.net.URL;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

/** Owns the shell: sidebar navigation, top bar, profile, notifications and logout. */
public class AdminShellController implements Initializable, PageLifecycle {

    /** Rail width when the sidebar is open and when it is collapsed to icons. */
    private static final double SIDEBAR_EXPANDED = 232;
    private static final double SIDEBAR_COLLAPSED = 65;
    private static final Duration SIDEBAR_SLIDE = Duration.millis(200);
    /** Fast ease-out slide for the active sidebar highlight pill. */
    private static final Duration NAV_HIGHLIGHT_SLIDE = Duration.millis(210);
    private static final Interpolator NAV_HIGHLIGHT_EASE =
            Interpolator.SPLINE(0.22, 1, 0.36, 1);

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

    @FXML private Region navHighlight;
    @FXML private VBox sidebar;
    @FXML private VBox brandBox;
    @FXML private ImageView brandLogo;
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
    private Button activeNavButton;
    private Timeline navHighlightAnimation;

    private String currentPage = "dashboard";
    private final Map<String, Parent> pageCache = new HashMap<>();
    private final Map<String, AdminPage> pageControllers = new HashMap<>();
    private Transition pageTransition;
    private Transition pageTitleTransition;
    private Transition popoverTransition;
    private Circle notificationDot;
    private final Popup notificationPopover = createPopover();
    private final Popup accountPopover = createPopover();
    private boolean hiddenByNavigator;
    private boolean disposed;

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        updateNotificationDot();
        if (!hiddenByNavigator) {
            return;
        }
        hiddenByNavigator = false;
        AdminPage current = pageControllers.get(currentPage);
        if (current != null) {
            safeShown(current);
            try {
                current.refresh();
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        hiddenByNavigator = true;
        AdminPage current = pageControllers.get(currentPage);
        if (current != null) {
            safeHidden(current);
        }
        stopShellAnimations();
        AdminModalHost.hideAll();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        for (AdminPage page : pageControllers.values()) {
            safeDispose(page);
        }
        pageControllers.clear();
        pageCache.clear();
        stopShellAnimations();
        if (contentPane != null) {
            contentPane.getChildren().clear();
        }
        hidePopover(notificationPopover);
        hidePopover(accountPopover);
        AdminModalHost.detach();
        AdminSession.setNavigator(null);
        AdminNotifications.reset();
    }

    private void stopShellAnimations() {
        if (sidebarAnimation != null) {
            sidebarAnimation.stop();
            sidebarAnimation = null;
            if (sidebar != null) {
                sidebarProgress.set(sidebarCollapsed ? 1 : 0);
                applySidebarProgress(sidebarProgress.get());
                updateToggle(sidebarCollapsed);
                updateNavTooltips();
            }
        }
        if (pageTitleTransition != null) {
            pageTitleTransition.stop();
            pageTitleTransition = null;
            if (pageTitle != null) {
                pageTitle.setOpacity(1);
                pageTitle.setTranslateX(0);
            }
        }
        if (popoverTransition != null) {
            popoverTransition.stop();
            popoverTransition = null;
        }
        if (pageTransition != null) {
            pageTransition.stop();
            pageTransition = null;
        }
        if (navHighlightAnimation != null) {
            navHighlightAnimation.stop();
            navHighlightAnimation = null;
            snapNavHighlight(activeNavButton);
        }
        hidePopover(notificationPopover);
        hidePopover(accountPopover);
    }

    private static void hidePopover(Popup popup) {
        if (popup != null) {
            popup.hide();
            popup.getContent().clear();
        }
    }

    private static void safeHidden(AdminPage page) {
        try {
            page.onPageHidden();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    private static void safeShown(AdminPage page) {
        try {
            page.onPageShown();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    private static void safeDispose(AdminPage page) {
        try {
            page.dispose();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        Branding.install(brandLogo);
        AdminModalHost.attach(modalOverlay, adminContent);
        AdminSession.setNavigator(this::navigate);
        AdminNotifications.reset();

        navButtons.put("dashboard", navDashboard);
        navButtons.put("users", navUsers);
        navButtons.put("assets", navAssets);
        navButtons.put("reports", navReports);
        navButtons.put("logs", navLogs);
        navButtons.forEach((page, button) -> registerNavEntry(button));
        registerNavEntry(logoutButton);
        installNavHighlightTracking();
        applyShellIcons();
        updateNotificationDot();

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
        if (disposed) {
            return;
        }
        try {
            Parent view = pageCache.get(page);
            boolean cached = view != null;
            AdminPage adminPage;
            if (!cached) {
                FXMLLoader loader = new FXMLLoader(
                        getClass().getResource("/fxml/MainApp/" + file));
                view = loader.load();
                pageCache.put(page, view);
                adminPage = loader.getController() instanceof AdminPage loaded ? loaded : null;
                if (adminPage != null) {
                    pageControllers.put(page, adminPage);
                }
            } else {
                adminPage = pageControllers.get(page);
            }

            if (!page.equals(currentPage)) {
                AdminPage leaving = pageControllers.get(currentPage);
                if (leaving != null) {
                    safeHidden(leaving);
                }
            }
            if (pageTransition != null) {
                pageTransition.stop();
                pageTransition = null;
            }
            contentPane.getChildren().setAll(view);
            currentPage = page;
            setActiveNav(page);
            updateNotificationDot();
            if (adminPage != null) {
                safeShown(adminPage);
                if (cached) {
                    try {
                        adminPage.refresh();
                    } catch (RuntimeException e) {
                        e.printStackTrace();
                    }
                }
            }
            pageTransition = Animations.fadeInUp(view);
            if (pageTitle != null) {
                setPageTitle(switch (page) {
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
                brandBox.setManaged(!collapse);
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
            // Hidden nodes must also leave the layout: otherwise the brand's
            // minimum width keeps the header wider than the collapsed rail,
            // pushing the expand chevron to the clipped right edge.
            boolean hidden = progress >= 0.999;
            brandBox.setOpacity(1 - progress);
            brandBox.setVisible(!hidden);
            brandBox.setManaged(!hidden);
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
        if (notificationsButton != null && notificationsButton.getGraphic() != null) {
            Node bell = notificationsButton.getGraphic();
            notificationDot = new Circle(4.5);
            notificationDot.getStyleClass().add("notification-dot");
            notificationDot.setMouseTransparent(true);
            notificationDot.setManaged(false);
            notificationDot.setVisible(false);
            StackPane bellWrap = new StackPane(bell, notificationDot);
            bellWrap.setPickOnBounds(false);
            bellWrap.setPrefSize(20, 20);
            bellWrap.setMinSize(20, 20);
            bellWrap.setMaxSize(20, 20);
            bellWrap.widthProperty().addListener((observable, before, after) -> {
                if (notificationDot != null) {
                    notificationDot.setLayoutX(after.doubleValue() - 2);
                    notificationDot.setLayoutY(2);
                }
            });
            StackPane.setAlignment(bell, Pos.CENTER);
            notificationsButton.setGraphic(bellWrap);
        }
        Icons.on(settingsButton, Feather.SETTINGS, 16);
        Icons.on(accountButton, Feather.USER, 16);
    }

    /** Shows the red dot on the bell while unread notifications exist. */
    private void updateNotificationDot() {
        if (notificationDot == null) {
            return;
        }
        try {
            notificationDot.setVisible(AdminNotifications.hasUnread());
        } catch (SQLException | RuntimeException e) {
            notificationDot.setVisible(false);
        }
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
        Button next = navButtons.get(page);
        Button previous = activeNavButton;
        activeNavButton = next;
        if (next == previous) {
            if (navHighlightAnimation == null) {
                snapNavHighlight(next);
            }
        } else {
            moveNavHighlight(previous, next, true);
        }
    }

    /** Keeps the sliding highlight aligned when the sidebar re-lays out. */
    private void installNavHighlightTracking() {
        for (Button button : navButtons.values()) {
            if (button == null) {
                continue;
            }
            button.boundsInParentProperty().addListener((observable, before, after) -> {
                if (button == activeNavButton && navHighlightAnimation == null) {
                    snapNavHighlight(button);
                }
            });
        }
    }

    private void snapNavHighlight(Button button) {
        if (navHighlight == null || button == null) {
            return;
        }
        Bounds bounds = button.getBoundsInParent();
        if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
            return;
        }
        navHighlight.resize(bounds.getWidth(), bounds.getHeight());
        navHighlight.setLayoutX(bounds.getMinX());
        navHighlight.setLayoutY(bounds.getMinY());
    }

    private void moveNavHighlight(Button previous, Button next, boolean animate) {
        if (navHighlight == null) {
            return;
        }
        if (navHighlightAnimation != null) {
            navHighlightAnimation.stop();
            navHighlightAnimation = null;
        }
        if (next == null) {
            return;
        }
        Bounds target = next.getBoundsInParent();
        if (target.getWidth() <= 0 || target.getHeight() <= 0) {
            // First layout pass has not run yet: the bounds listener snaps it.
            javafx.application.Platform.runLater(() -> {
                if (activeNavButton == next && navHighlightAnimation == null) {
                    snapNavHighlight(next);
                }
            });
            return;
        }
        double fromY = navHighlight.getLayoutY();
        if (!animate || previous == null || navHighlight.getHeight() <= 0
                || Math.abs(fromY - target.getMinY()) < 0.5) {
            snapNavHighlight(next);
            return;
        }
        navHighlight.resize(target.getWidth(), target.getHeight());
        navHighlight.setLayoutX(target.getMinX());
        navHighlight.setLayoutY(fromY);
        Timeline slide = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(navHighlight.layoutYProperty(), fromY)),
                new KeyFrame(NAV_HIGHLIGHT_SLIDE,
                        new KeyValue(navHighlight.layoutYProperty(), target.getMinY(),
                                NAV_HIGHLIGHT_EASE)));
        slide.setOnFinished(event -> {
            if (navHighlightAnimation == slide) {
                navHighlightAnimation = null;
                snapNavHighlight(next);
            }
        });
        navHighlightAnimation = slide;
        slide.play();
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
            }, this::updateNotificationDot);
            ThemeManager.apply(root);
            notificationPopover.getContent().setAll(root);
            showPopover(notificationPopover, notificationsButton, 430);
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
        StackPane avatar = new StackPane();
        avatar.getStyleClass().add("admin-account-avatar");
        avatar.setMinSize(48, 48);
        avatar.setPrefSize(48, 48);
        avatar.setMaxSize(48, 48);
        AvatarPicker.fillAccountAvatar(avatar, admin.id(), username,
                "admin-account-avatar-letter", 48);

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
                region.setPrefSize(600, 470);
            }
            loader.<AdminSettingsController>getController().init(
                    contentPane.getScene(), () -> navigate(currentPage));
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
        AdminNotifications.reset();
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
            loader.<ProfileDialogController>getController().init(this::refreshAdminLabel, this::logout);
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

    /** Fades and slides the top-bar page label from left to right when switching pages. */
    private void setPageTitle(String title) {
        if (pageTitleTransition != null) {
            pageTitleTransition.stop();
            pageTitleTransition = null;
        }
        String current = pageTitle.getText();
        if (title.equals(current)) {
            pageTitle.setOpacity(1);
            pageTitle.setTranslateX(0);
            return;
        }
        if (current == null || current.isBlank()) {
            pageTitle.setText(title);
            pageTitle.setOpacity(1);
            pageTitle.setTranslateX(0);
            return;
        }

        Timeline out = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(pageTitle.opacityProperty(), 1),
                        new KeyValue(pageTitle.translateXProperty(), 0)),
                new KeyFrame(Duration.millis(110),
                        new KeyValue(pageTitle.opacityProperty(), 0, Interpolator.EASE_IN),
                        new KeyValue(pageTitle.translateXProperty(), 10, Interpolator.EASE_IN)));
        Timeline in = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(pageTitle.opacityProperty(), 0),
                        new KeyValue(pageTitle.translateXProperty(), -10)),
                new KeyFrame(Duration.millis(180),
                        new KeyValue(pageTitle.opacityProperty(), 1, Interpolator.EASE_OUT),
                        new KeyValue(pageTitle.translateXProperty(), 0, Interpolator.EASE_OUT)));
        out.setOnFinished(event -> pageTitle.setText(title));
        SequentialTransition transition = new SequentialTransition(out, in);
        pageTitleTransition = transition;
        transition.setOnFinished(event -> {
            if (pageTitleTransition == transition) {
                pageTitleTransition = null;
            }
            pageTitle.setOpacity(1);
            pageTitle.setTranslateX(0);
        });
        transition.play();
    }

    private void showPopover(Popup popup, Node anchor, double width) {
        if (anchor == null || anchor.getScene() == null) {
            return;
        }
        Bounds bounds = anchor.localToScreen(anchor.getBoundsInLocal());
        if (bounds != null) {
            Node content = popup.getContent().isEmpty() ? null : popup.getContent().get(0);
            if (content != null) {
                content.setOpacity(1);
                content.setTranslateY(-14);
            }
            popup.show(anchor, bounds.getMaxX() - width, bounds.getMaxY() + 8);
            // The popup's scene root paints the admin page background as a
            // square behind the rounded card; keep only the rounded card visible.
            if (content != null && content.getScene() != null) {
                content.getScene().setFill(javafx.scene.paint.Color.TRANSPARENT);
                Node popupRoot = content.getScene().getRoot();
                String style = popupRoot.getStyle() == null ? "" : popupRoot.getStyle();
                if (!style.contains("-fx-background-color: transparent")) {
                    popupRoot.setStyle(style + " -fx-background-color: transparent;");
                }
            }
            if (content != null) {
                animatePopoverIn(content);
            }
        }
    }

    /** Drops the popover smoothly from the top without fading. */
    private void animatePopoverIn(Node content) {
        TranslateTransition drop = new TranslateTransition(Duration.millis(230), content);
        drop.setFromY(-14);
        drop.setToY(0);
        drop.setInterpolator(Interpolator.EASE_OUT);
        popoverTransition = drop;
        drop.setOnFinished(event -> {
            if (popoverTransition == drop) {
                popoverTransition = null;
            }
            content.setTranslateY(0);
        });
        drop.play();
    }

    private static void showError(String message) {
        AdminModalHost.showMessage("Admin error", message);
    }
}
