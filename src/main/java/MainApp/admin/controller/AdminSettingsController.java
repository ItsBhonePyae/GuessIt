package MainApp.admin.controller;

import MainApp.admin.util.AdminModalHost;
import MainApp.admin.util.ThemeManager;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** Actions and appearance controls in the admin settings modal. */
public class AdminSettingsController {

    @FXML private VBox root;
    @FXML private HBox baseSwatches;
    @FXML private HBox accentSwatches;
    @FXML private Label baseSummary;
    @FXML private Label accentSummary;

    private Scene ownerScene;
    private Runnable refreshAction;
    private Runnable logoutAction;
    private final List<Button> baseButtons = new ArrayList<>();
    private final List<Button> accentButtons = new ArrayList<>();

    public void init(Scene ownerScene, Runnable refreshAction, Runnable logoutAction) {
        this.ownerScene = ownerScene;
        this.refreshAction = refreshAction;
        this.logoutAction = logoutAction;
        buildSwatches();
        refreshSelection();
    }

    private void buildSwatches() {
        baseSwatches.getChildren().clear();
        baseButtons.clear();
        List<ThemeManager.BaseColor> bases = ThemeManager.bases();
        for (int i = 0; i < bases.size(); i++) {
            ThemeManager.BaseColor base = bases.get(i);
            Button swatch = new Button();
            swatch.getStyleClass().add("theme-swatch");
            swatch.setFocusTraversable(false);
            // Show the surface as a frame around the page colour so dark
            // bases with subtle contrast still read as swatches.
            swatch.setStyle("-fx-background-color: " + base.surface() + ", " + base.bg()
                    + "; -fx-background-insets: 0, 7;");
            swatch.setTooltip(new Tooltip(base.label() + " \u2014 " + base.mood()));
            final int index = i;
            swatch.setOnAction(event -> chooseBase(index));
            baseButtons.add(swatch);
            baseSwatches.getChildren().add(swatch);
        }

        accentSwatches.getChildren().clear();
        accentButtons.clear();
        List<ThemeManager.AccentColor> accents = ThemeManager.accents();
        for (int i = 0; i < accents.size(); i++) {
            ThemeManager.AccentColor accent = accents.get(i);
            Button swatch = new Button();
            swatch.getStyleClass().addAll("theme-swatch", "theme-swatch-accent");
            swatch.setFocusTraversable(false);
            swatch.setStyle("-fx-background-color: " + accent.fill() + ";");
            swatch.setTooltip(new Tooltip(accent.label() + " \u2014 " + accent.mood()));
            final int index = i;
            swatch.setOnAction(event -> chooseAccent(index));
            accentButtons.add(swatch);
            accentSwatches.getChildren().add(swatch);
        }
    }

    private void chooseBase(int index) {
        ThemeManager.setBaseIndex(index);
        applyTheme();
        refreshSelection();
    }

    private void chooseAccent(int index) {
        ThemeManager.setAccentIndex(index);
        applyTheme();
        refreshSelection();
    }

    private void applyTheme() {
        if (ownerScene != null) {
            ThemeManager.apply(ownerScene);
        }
        Scene dialogScene = root.getScene();
        if (dialogScene != null && dialogScene != ownerScene) {
            ThemeManager.apply(dialogScene);
        }
    }

    private void refreshSelection() {
        int selectedBase = ThemeManager.baseIndex();
        for (int i = 0; i < baseButtons.size(); i++) {
            setSelected(baseButtons.get(i), i == selectedBase);
        }
        int selectedAccent = ThemeManager.accentIndex();
        for (int i = 0; i < accentButtons.size(); i++) {
            setSelected(accentButtons.get(i), i == selectedAccent);
        }
        ThemeManager.BaseColor base = ThemeManager.base();
        ThemeManager.AccentColor accent = ThemeManager.accent();
        baseSummary.setText("Base colour: " + base.label() + " (" + base.mood() + ")");
        accentSummary.setText("Accent colour: " + accent.label() + " (" + accent.mood() + ")");
    }

    private static void setSelected(Button button, boolean selected) {
        button.getStyleClass().remove("selected");
        if (selected) {
            button.getStyleClass().add("selected");
        }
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
}
