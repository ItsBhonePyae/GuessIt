package MainApp.admin.controller;

import MainApp.admin.util.ThemeManager;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import MainApp.admin.util.AdminModalHost;

/** Actions and appearance controls in the admin settings modal. */
public class AdminSettingsController {

    @FXML private VBox root;
    @FXML private Label themeStatus;
    @FXML private Button themeButton;

    private Scene ownerScene;
    private Runnable refreshAction;
    private Runnable logoutAction;

    public void init(Scene ownerScene, Runnable refreshAction, Runnable logoutAction) {
        this.ownerScene = ownerScene;
        this.refreshAction = refreshAction;
        this.logoutAction = logoutAction;
        updateThemeText();
    }

    @FXML
    void toggleTheme() {
        ThemeManager.toggle();
        ThemeManager.apply(ownerScene);
        ThemeManager.apply(root.getScene());
        updateThemeText();
    }

    @FXML
    void refreshPage() {
        close();
        refreshAction.run();
    }

    @FXML
    void logout() {
        close();
        logoutAction.run();
    }

    @FXML
    void close() {
        AdminModalHost.hide();
    }

    private void updateThemeText() {
        boolean dark = ThemeManager.isDark();
        themeStatus.setText(dark
                ? "The dark appearance is currently active."
                : "The light appearance is currently active.");
        themeButton.setText(dark ? "Switch to light" : "Switch to dark");
    }
}
