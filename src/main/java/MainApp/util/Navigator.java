package MainApp.util;

import MainApp.controller.EmailVerificationController;
import MainApp.admin.util.ThemeManager;
import MainApp.model.User;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Single-stage navigator with shared auth tabs and animated page transitions. */
public final class Navigator {
    private static final Map<String, Parent> CACHE = new HashMap<>();
    private static Stage stage;
    private static String currentKey = "";
    private static Parent currentPage;
    private static Transition pageTransition;
    private static SequentialTransition loaderTransition;
    private static AuthHost authHost;

    private Navigator() {
    }

    public static void bind(Stage value) {
        if (stage != value) {
            stopTransitions();
            currentPage = null;
            currentKey = "";
        }
        stage = value;
    }

    public static Stage stage() {
        return stage;
    }

    public static void go(String page) {
        if (isAuth(page)) {
            showAuth(page);
            return;
        }
        if ("admin".equals(page) && !Session.isAdmin()) {
            go("menu");
            return;
        }
        if (!"menu".equals(page) && !"cards".equals(page) && !"movie".equals(page)
                && !"celebrity".equals(page) && !"admin".equals(page)
                && !"play".equals(page) && !"result".equals(page)) {
            showAuth("login");
            return;
        }

        String file = switch (page) {
            case "menu" -> "MainMenu.fxml";
            case "cards" -> "MenuCards.fxml";
            case "admin" -> "AdminShell.fxml";
            case "movie" -> "MovieLobby.fxml";
            case "play" -> "Play.fxml";
            case "result" -> "Result.fxml";
            case "celebrity" -> "CelebrityLobby.fxml";
            default -> throw new IllegalArgumentException("Unknown page: " + page);
        };
        try {
            Parent root = CACHE.get(page);
            if (root == null) {
                String resourcePath = "/fxml/MainApp/" + file;
                java.net.URL resource = Navigator.class.getResource(resourcePath);
                if (resource == null) {
                    throw new IllegalStateException(
                            "Missing FXML resource " + resourcePath
                                    + ". Rebuild the project resources in IntelliJ.");
                }
                FXMLLoader loader = new FXMLLoader(resource);
                root = loader.load();
                CACHE.put(page, root);
            }
            swap(root, page);
        } catch (IOException e) {
            throw new IllegalStateException("Could not open " + file, e);
        }
    }

    public static void show(Parent root, String key) {
        CACHE.put(key, root);
        swap(root, key);
    }

    public static void clear(String page) {
        CACHE.remove(page);
    }

    public static boolean showEmailVerification(User user) {
        return EmailVerificationController.show(user);
    }

    /** Shows the reference loading scrim, then fades and raises the new page. */
    private static void swap(Parent next, String key) {
        if (stage == null) {
            throw new IllegalStateException("Navigator has not been bound to a stage.");
        }

        Scene scene = stage.getScene();
        if (currentPage == next && scene != null) {
            return;
        }

        stopTransitions();
        if (currentPage != null) {
            currentPage.setOpacity(1);
            currentPage.setTranslateY(0);
        }
        detachFromPreviousWrapper(next);

        currentKey = key;

        StackPane transition = createTransition(next);
        if (scene == null) {
            Scene created = new Scene(transition, 1320, 860);
            stage.setScene(created);
            scene = created;
        } else {
            scene.setRoot(transition);
        }
        if ("admin".equals(key)) {
            ThemeManager.apply(scene);
        } else {
            applyTheme(scene);
        }

        currentPage = next;
        revealPage(next);
        hideLoader(transition);
    }

    private static boolean isAuth(String key) {
        return "login".equals(key) || "register".equals(key);
    }

    private static void showAuth(String key) {
        if (stage == null) {
            throw new IllegalStateException("Navigator has not been bound to a stage.");
        }
        if (authHost == null) {
            authHost = AuthHost.load();
        }

        boolean switchingMode = currentPage == authHost.root
                && isAuth(currentKey)
                && stage.getScene() != null;
        stopTransitions();
        authHost.setMode("register".equals(key), switchingMode);

        if (switchingMode) {
            currentKey = key;
            return;
        }
        swap(authHost.root, key);
    }

    private static void detachFromPreviousWrapper(Parent page) {
        if (page.getParent() instanceof StackPane previousWrapper) {
            previousWrapper.getChildren().remove(page);
        }
    }

    private static StackPane createTransition(Parent page) {
        page.setOpacity(0.82);
        page.setTranslateY(8);

        Region scrim = new Region();
        scrim.setStyle("-fx-background-color: rgba(8,7,6,0.78);");

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(34, 34);
        spinner.setMaxSize(34, 34);
        spinner.setStyle("-fx-progress-color: #c6a15b;");

        Label label = new Label("Loading");
        label.setStyle("-fx-font-family: 'Segoe UI'; -fx-font-size: 12px;"
                + " -fx-text-fill: #c5ccd4;");
        VBox loader = new VBox(11, spinner, label);
        loader.setAlignment(Pos.CENTER);
        loader.setPadding(new Insets(16, 22, 16, 22));
        loader.setStyle("-fx-background-color: rgba(20,17,14,0.94);"
                + " -fx-background-radius: 8;");

        StackPane loadingLayer = new StackPane(scrim, loader);
        loadingLayer.setPickOnBounds(true);
        return new StackPane(page, loadingLayer);
    }

    private static void revealPage(Parent page) {
        FadeTransition reveal = new FadeTransition(Duration.millis(360), page);
        reveal.setFromValue(0.82);
        reveal.setToValue(1);
        reveal.setInterpolator(Interpolator.EASE_OUT);

        TranslateTransition rise = new TranslateTransition(Duration.millis(380), page);
        rise.setFromY(8);
        rise.setToY(0);
        rise.setInterpolator(Interpolator.EASE_OUT);

        pageTransition = new ParallelTransition(reveal, rise);
        pageTransition.setOnFinished(e -> {
            page.setOpacity(1);
            page.setTranslateY(0);
            pageTransition = null;
        });
        pageTransition.play();
    }

    private static void hideLoader(StackPane transition) {
        Region loadingLayer = (Region) transition.getChildren().get(1);
        FadeTransition fade = new FadeTransition(Duration.millis(280), loadingLayer);
        fade.setFromValue(1);
        fade.setToValue(0);
        fade.setInterpolator(Interpolator.EASE_OUT);
        fade.setOnFinished(event -> transition.getChildren().remove(loadingLayer));
        loaderTransition = new SequentialTransition(
                new PauseTransition(Duration.millis(140)), fade);
        loaderTransition.play();
    }

    private static void stopTransitions() {
        if (pageTransition != null) {
            pageTransition.stop();
            pageTransition = null;
        }
        if (loaderTransition != null) {
            loaderTransition.stop();
            loaderTransition = null;
        }
        if (authHost != null) {
            authHost.stopAnimations();
        }
    }

    private static void applyTheme(Scene scene) {
        scene.setFill(javafx.scene.paint.Color.web("#0b0e12"));
        String url = Navigator.class.getResource("/fxml/MainApp/AppTheme.css").toExternalForm();
        if (!scene.getStylesheets().contains(url)) {
            scene.getStylesheets().setAll(url);
        }
    }

    private static final class AuthHost {
        private final Parent root;
        private final StackPane formHost = new StackPane();
        private final Node loginForm;
        private final Node registerForm;
        private final Label signInTab;
        private final Label registerTab;
        private final DoubleProperty tabPosition = new SimpleDoubleProperty();
        private Timeline tabAnimation;
        private FadeTransition formAnimation;
        private boolean registerMode;

        private AuthHost(FXMLLoader loginLoader, FXMLLoader registerLoader,
                         Parent loginRoot) {
            root = loginRoot;
            VBox loginPanel = node(loginLoader, "authPanel", VBox.class);
            VBox registerPanel = node(registerLoader, "authPanel", VBox.class);
            GridPane tabs = node(loginLoader, "authTabs", GridPane.class);
            loginForm = node(loginLoader, "authForm", VBox.class);
            registerForm = node(registerLoader, "authForm", VBox.class);
            signInTab = node(loginLoader, "signInTab", Label.class);
            registerTab = node(loginLoader, "registerTab", Label.class);

            int formIndex = loginPanel.getChildren().indexOf(loginForm);
            Insets formMargin = VBox.getMargin(loginForm);
            loginPanel.getChildren().remove(loginForm);
            registerPanel.getChildren().remove(registerForm);

            formHost.setAlignment(Pos.TOP_LEFT);
            formHost.setMaxWidth(Double.MAX_VALUE);
            formHost.getChildren().addAll(loginForm, registerForm);
            StackPane.setAlignment(loginForm, Pos.TOP_LEFT);
            StackPane.setAlignment(registerForm, Pos.TOP_LEFT);
            VBox.setMargin(formHost, formMargin);
            loginPanel.getChildren().add(formIndex, formHost);

            int tabsIndex = loginPanel.getChildren().indexOf(tabs);
            loginPanel.getChildren().remove(tabs);
            tabs.setMaxWidth(Double.MAX_VALUE);
            Region indicator = new Region();
            indicator.setMinHeight(46);
            indicator.setPrefHeight(46);
            indicator.setMaxHeight(46);
            indicator.setStyle("-fx-background-color: #c6a15b; -fx-background-radius: 4;");

            StackPane tabTrack = new StackPane(indicator, tabs);
            tabTrack.setMinHeight(46);
            tabTrack.setPrefHeight(46);
            tabTrack.setMaxHeight(46);
            indicator.prefWidthProperty().bind(tabTrack.widthProperty().divide(2));
            indicator.maxWidthProperty().bind(tabTrack.widthProperty().divide(2));
            indicator.translateXProperty().bind(
                    tabPosition.multiply(tabTrack.widthProperty().divide(2)));
            StackPane.setAlignment(indicator, Pos.CENTER_LEFT);
            loginPanel.getChildren().add(tabsIndex, tabTrack);

            signInTab.getStyleClass().remove("tab-active");
            registerTab.getStyleClass().remove("tab-active");
            if (!signInTab.getStyleClass().contains("tab")) {
                signInTab.getStyleClass().add("tab");
            }
            if (!registerTab.getStyleClass().contains("tab")) {
                registerTab.getStyleClass().add("tab");
            }
            signInTab.setOnMouseClicked(event -> Navigator.go("login"));
            registerTab.setOnMouseClicked(event -> Navigator.go("register"));
            registerMode = true;
            setMode(false, false);
        }

        private static AuthHost load() {
            try {
                FXMLLoader loginLoader = new FXMLLoader(
                        Navigator.class.getResource("/fxml/MainApp/Login.fxml"));
                Parent loginRoot = loginLoader.load();
                FXMLLoader registerLoader = new FXMLLoader(
                        Navigator.class.getResource("/fxml/MainApp/Register.fxml"));
                registerLoader.load();
                return new AuthHost(loginLoader, registerLoader, loginRoot);
            } catch (IOException e) {
                throw new IllegalStateException("Could not open the shared authentication page.", e);
            }
        }

        private static <T> T node(FXMLLoader loader, String id, Class<T> type) {
            Object value = loader.getNamespace().get(id);
            if (!type.isInstance(value)) {
                throw new IllegalStateException("Authentication FXML is missing " + id + ".");
            }
            return type.cast(value);
        }

        private void setMode(boolean register, boolean animate) {
            if (registerMode == register) {
                return;
            }
            stopAnimations();

            Node outgoing = register ? loginForm : registerForm;
            Node incoming = register ? registerForm : loginForm;
            outgoing.setVisible(false);
            outgoing.setManaged(false);
            outgoing.setOpacity(1);
            incoming.setManaged(true);
            incoming.setVisible(true);
            setTabStyle(register);

            if (!animate) {
                tabPosition.set(register ? 1 : 0);
                incoming.setOpacity(1);
            } else {
                incoming.setOpacity(0);
                formAnimation = new FadeTransition(Duration.millis(180), incoming);
                formAnimation.setFromValue(0);
                formAnimation.setToValue(1);
                formAnimation.setInterpolator(Interpolator.EASE_OUT);
                formAnimation.setOnFinished(event -> {
                    incoming.setOpacity(1);
                    formAnimation = null;
                });
                formAnimation.play();

                tabAnimation = new Timeline(new KeyFrame(Duration.millis(220),
                        new KeyValue(tabPosition, register ? 1 : 0, Interpolator.EASE_BOTH)));
                tabAnimation.setOnFinished(event -> tabAnimation = null);
                tabAnimation.play();
            }
            registerMode = register;
        }

        private void setTabStyle(boolean register) {
            signInTab.setStyle(register ? "" : "-fx-text-fill: #1a1409;");
            registerTab.setStyle(register ? "-fx-text-fill: #1a1409;" : "");
        }

        private void stopAnimations() {
            if (formAnimation != null) {
                formAnimation.stop();
                formAnimation = null;
            }
            if (tabAnimation != null) {
                tabAnimation.stop();
                tabAnimation = null;
            }
            (registerMode ? registerForm : loginForm).setOpacity(1);
            tabPosition.set(registerMode ? 1 : 0);
        }
    }
}