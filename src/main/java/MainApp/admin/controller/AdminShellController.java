package MainApp.admin.controller;

import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.animation.Transition;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import MainApp.util.AuthLogout;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.admin.dao.AdminDao;
import MainApp.admin.dao.LogDao;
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

    @FXML private StackPane contentPane;
    @FXML private Label pageTitle;
    @FXML private Label topAdminName;
    @FXML private TextField globalSearch;

    private String currentPage = "dashboard";
    private final Map<String, Parent> pageCache = new HashMap<>();
    private final Map<String, AdminPage> pageControllers = new HashMap<>();
    private Transition pageTransition;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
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
    void showProfile() {
        openDialog("ProfileDialog.fxml", "Profile settings", 520, 470);
    }

    @FXML
    void showNotifications() {
        openDialog("NotificationsPopup.fxml", "Notifications", 520, 460);
    }

    @FXML
    void showSettings(ActionEvent event) {
        ContextMenu menu = new ContextMenu();
        MenuItem profile = new MenuItem("Edit profile");
        profile.setOnAction(e -> showProfile());
        MenuItem refresh = new MenuItem("Refresh this page");
        refresh.setOnAction(e -> navigate(currentPage));
        MenuItem theme = new MenuItem(ThemeManager.menuLabel());
        theme.setOnAction(e -> {
            ThemeManager.toggle();
            ThemeManager.apply(contentPane.getScene());
        });
        MenuItem logout = new MenuItem("Logout");
        logout.setOnAction(e -> logout());
        menu.getItems().setAll(profile, refresh, theme, logout);
        menu.show((javafx.scene.Node) event.getSource(), javafx.geometry.Side.BOTTOM, 0, 0);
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
            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(contentPane.getScene().getWindow());
            stage.setTitle(title);
            Scene dialogScene = new Scene(root, width, height);
            ThemeManager.apply(dialogScene);
            stage.setScene(dialogScene);
            stage.setResizable(false);
            stage.setOnShown(event -> ModalPositioning.centerOnOwner(stage,
                    contentPane.getScene().getWindow()));
            Animations.fadeInUp(root);
            stage.showAndWait();

            // A profile edit changes the session name/email, so refresh the label.
            AdminUser admin = AdminDao.reload(AdminSession.id());
            if (topAdminName != null && admin != null) {
                topAdminName.setText(admin.username());
            }
        } catch (IOException | java.sql.SQLException | RuntimeException e) {
            showError("Could not open " + title + ": " + e.getMessage());
        }
    }

    private static void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
