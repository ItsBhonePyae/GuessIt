package MainApp.util;

import MainApp.controller.EmailVerificationController;
import MainApp.controller.EasterEggBadge;
import MainApp.admin.util.ThemeManager;
import MainApp.model.User;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.Timeline;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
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
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Single-stage navigator with shared auth tabs and animated page transitions. */
public final class Navigator {
    private static final Map<String, Parent> CACHE = new HashMap<>();
    private static final Map<String, PageLifecycle> LIFECYCLES = new HashMap<>();
    private static Stage stage;
    private static String currentKey = "";
    private static String previousKey = "";
    private static Parent currentPage;
    private static PageLifecycle currentController;
    private static Transition pageTransition;
    private static SequentialTransition loaderTransition;
    private static RotateTransition loaderSpin;
    private static EasterEggBadge loadingEgg;
    private static AuthHost authHost;
    private static ParallelTransition authToLandingTransition;
    private static StackPane authOverlayWrapper;
    private static String authOverlayRootStyle = "";
    private static String authOverlayBackdropStyle = "";
    private static StackPane landingLoaderOverlay;
    private static VBox landingLoaderCard;
    private static Region landingLoaderScrim;
    private static RotateTransition landingLoaderSpin;
    private static FadeTransition landingLoaderHide;
    private static boolean landingLoadInFlight;
    private static StackPane flowerLoaderOverlay;
    private static RotateTransition flowerLoaderSpin;

    private Navigator() {
    }

    public static void bind(Stage value) {
        if (stage != value) {
            stopTransitions();
            removeLandingLoader();
            landingLoadInFlight = false;
            hideCurrent();
            disposeAllCached();
            currentPage = null;
            currentKey = "";
            previousKey = "";
        }
        stage = value;
    }

    public static Stage stage() {
        return stage;
    }

    /** Page key that was active before the current one (empty on first load). */
    public static String previousKey() {
        return previousKey;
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
                && !"song".equals(page) && !"celebrity".equals(page)
                && !"admin".equals(page)
                && !"play".equals(page) && !"result".equals(page)) {
            showAuth("login");
            return;
        }

        // Signing in / entering as guest: show the spinning flower loader
        // straight away and load the landing page off the FX thread so the
        // spinner keeps flowing smoothly during the short wait.
        if ("menu".equals(page) && isAuth(currentKey)
                && stage != null && stage.getScene() != null) {
            openLandingFromAuth("MainMenu.fxml");
            return;
        }

        String file = switch (page) {
            case "menu" -> "MainMenu.fxml";
            case "cards" -> "MenuCards.fxml";
            case "admin" -> "AdminShell.fxml";
            case "movie" -> "MovieLobby.fxml";
            case "song" -> "SongLobby.fxml";
            case "celebrity" -> "CelebrityLobby.fxml";
            case "play" -> "Play.fxml";
            case "result" -> "Result.fxml";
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
                if (loader.getController() instanceof PageLifecycle lifecycle) {
                    LIFECYCLES.put(page, lifecycle);
                }
            }
            swap(root, page);
        } catch (IOException e) {
            throw new IllegalStateException("Could not open " + file, e);
        }
    }

    /** Shows the shared spinning-flower loader over the current page. */
    public static void showFlowerLoader(String message) {
        removeFlowerLoader();
        if (stage == null || stage.getScene() == null) {
            return;
        }
        if (!(stage.getScene().getRoot() instanceof Pane root)) {
            return;
        }
        Region scrim = new Region();
        scrim.getStyleClass().add("page-loader-scrim");
        scrim.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        Node graphic;
        ImageView logo = new ImageView(Branding.logo());
        if (logo.getImage() != null) {
            logo.setFitWidth(54);
            logo.setFitHeight(54);
            logo.setPreserveRatio(true);
            logo.setSmooth(true);
            logo.getStyleClass().add("page-loader-logo");
            RotateTransition spin = new RotateTransition(Duration.millis(1100), logo);
            spin.setByAngle(360);
            spin.setCycleCount(RotateTransition.INDEFINITE);
            spin.setInterpolator(Interpolator.LINEAR);
            spin.play();
            flowerLoaderSpin = spin;
            graphic = logo;
        } else {
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setPrefSize(34, 34);
            spinner.setMaxSize(34, 34);
            spinner.getStyleClass().add("page-loader-spinner");
            graphic = spinner;
        }

        Label label = new Label(message == null || message.isBlank() ? "Loading" : message);
        label.getStyleClass().add("page-loader-label");
        VBox card = new VBox(11, graphic, label);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("landing-loader-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        StackPane overlay = new StackPane(scrim, card);
        overlay.getStyleClass().add("flower-loader-overlay");
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        overlay.setPickOnBounds(true);
        flowerLoaderOverlay = overlay;
        root.getChildren().add(overlay);
        overlay.toFront();
    }

    /** Removes the flower loader shown by {@link #showFlowerLoader(String)}. */
    public static void hideFlowerLoader() {
        removeFlowerLoader();
    }

    private static void removeFlowerLoader() {
        if (flowerLoaderSpin != null) {
            flowerLoaderSpin.stop();
            flowerLoaderSpin = null;
        }
        if (flowerLoaderOverlay != null
                && flowerLoaderOverlay.getParent() instanceof Pane parent) {
            parent.getChildren().remove(flowerLoaderOverlay);
        }
        flowerLoaderOverlay = null;
    }

    public static void show(Parent root, String key) {
        show(root, key, null);
    }

    /** Shows a page whose controller was loaded manually (tutorial, rounds, results). */
    public static void show(Parent root, String key, Object controller) {
        Parent previous = CACHE.get(key);
        PageLifecycle previousLifecycle = LIFECYCLES.remove(key);
        if (previous != null && previous != root) {
            if (previous == currentPage && previousLifecycle != null
                    && previousLifecycle == currentController) {
                hideCurrent();
            }
            if (previousLifecycle != null) {
                safeDispose(previousLifecycle);
            }
        }
        CACHE.put(key, root);
        if (controller instanceof PageLifecycle lifecycle) {
            LIFECYCLES.put(key, lifecycle);
        }
        swap(root, key);
    }

    public static void clear(String page) {
        CACHE.remove(page);
        PageLifecycle lifecycle = LIFECYCLES.remove(page);
        if (lifecycle == null) {
            return;
        }
        if (lifecycle == currentController) {
            safeHidden(lifecycle);
            currentController = null;
        }
        safeDispose(lifecycle);
    }

    private static void disposeAllCached() {
        for (PageLifecycle lifecycle : LIFECYCLES.values()) {
            safeDispose(lifecycle);
        }
        LIFECYCLES.clear();
        CACHE.clear();
        currentController = null;
    }

    private static void hideCurrent() {
        PageLifecycle lifecycle = currentController;
        currentController = null;
        if (lifecycle != null) {
            safeHidden(lifecycle);
        }
    }

    private static void safeHidden(PageLifecycle lifecycle) {
        try {
            lifecycle.onPageHidden();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    private static void safeShown(PageLifecycle lifecycle) {
        try {
            lifecycle.onPageShown();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    private static void safeDispose(PageLifecycle lifecycle) {
        try {
            lifecycle.dispose();
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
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
        hideCurrent();
        if (currentPage != null) {
            currentPage.setOpacity(1);
            currentPage.setTranslateY(0);
        }
        detachFromPreviousWrapper(next);

        if (!key.equals(currentKey)) {
            previousKey = currentKey;
        }
        currentKey = key;

        // Keep the trailer running when moving between pages that both show
        // it: attach() re-homes the same player instead of stopping/restarting.
        // Only detach when leaving a trailer page for a page without one; a
        // newly opened trailer page has already attached the player during its
        // FXML initialization, so detaching here would stop it again.
        if (isTrailerPage(previousKey) && !isTrailerPage(key)) {
            TrailerBackground.detach();
        }

        boolean softTransition = ("menu".equals(previousKey) && "cards".equals(key))
                || ("cards".equals(previousKey) && "menu".equals(key));
        // Signing in (or guest play) from the auth page reveals the landing
        // page with its own choreographed transition: no loader, no flash.
        boolean authToLanding = isAuth(previousKey) && "menu".equals(key);
        if (!authToLanding) {
            removeLandingLoader();
        }
        boolean showLoader = !softTransition && !authToLanding;
        if (softTransition || authToLanding) {
            next.setOpacity(1);
            next.setTranslateY(0);
        } else {
            next.setOpacity(0.82);
            next.setTranslateY(8);
        }
        StackPane transition = createTransition(next, key, showLoader);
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
            if (isAuth(key)) {
                // The sign-in page keeps the plain #212121 dark look and does
                // not follow the player's theme choice.
                PlayerTheme.applyLogin(scene);
            }
        }
        if (authToLanding) {
            prepareAuthOverlay(transition);
            attachLandingLoader(transition);
        }

        currentPage = next;
        currentController = LIFECYCLES.get(key);
        if (currentController != null) {
            safeShown(currentController);
        }
        TrailerBackground.applySettings();
        if (authToLanding) {
            playAuthToLanding(transition);
            fadeOutLandingLoader();
        } else if (softTransition) {
            // The page has its own transition (Menu Cards slides in); a second
            // fade/rise on top of it reads as a flash.
            next.setOpacity(1);
            next.setTranslateY(0);
        } else {
            revealPage(next);
            hideLoader(transition);
        }
    }

    private static boolean isAuth(String key) {
        return "login".equals(key) || "register".equals(key);
    }

    /** Pages that show the shared trailer backdrop. */
    private static boolean isTrailerPage(String key) {
        return "menu".equals(key) || "cards".equals(key) || isAuth(key)
                || "movie".equals(key) || "song".equals(key) || "celebrity".equals(key);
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
        // The trailer keeps playing across logout -> sign-in; re-home it.
        TrailerBackground.attach(authHost.authBackdrop);
    }

    private static void detachFromPreviousWrapper(Parent page) {
        if (page.getParent() instanceof StackPane previousWrapper) {
            previousWrapper.getChildren().remove(page);
        }
    }

    private static StackPane createTransition(Parent page, String key, boolean showLoader) {
        StackPane wrapper = new StackPane(page);
        if (showLoader) {
            Region scrim = new Region();
            scrim.getStyleClass().add("page-loader-scrim");

            Node loaderGraphic;
            ImageView logo = new ImageView(Branding.logo());
            if (logo.getImage() != null) {
                logo.setFitWidth(46);
                logo.setFitHeight(46);
                logo.setPreserveRatio(true);
                logo.setSmooth(true);
                logo.getStyleClass().add("page-loader-logo");
                loaderSpin = new RotateTransition(Duration.millis(1600), logo);
                loaderSpin.setByAngle(360);
                loaderSpin.setCycleCount(RotateTransition.INDEFINITE);
                loaderSpin.setInterpolator(Interpolator.LINEAR);
                loaderSpin.play();
                loaderGraphic = logo;
            } else {
                ProgressIndicator spinner = new ProgressIndicator();
                spinner.setPrefSize(34, 34);
                spinner.setMaxSize(34, 34);
                spinner.getStyleClass().add("page-loader-spinner");
                loaderGraphic = spinner;
            }

            Label label = new Label("Loading");
            label.getStyleClass().add("page-loader-label");
            VBox loader = new VBox(11, loaderGraphic, label);
            loader.setAlignment(Pos.CENTER);
            loader.getStyleClass().add("page-loader");

            StackPane loadingLayer = new StackPane(scrim, loader);
            loadingLayer.setPickOnBounds(true);
            wrapper.getChildren().add(loadingLayer);
        }

        // The Easter Egg badge belongs to the player landing menu only.
        if ("menu".equals(key) || "cards".equals(key)) {
            EasterEggBadge egg = EasterEggBadge.createForLoadingPage();
            if (egg != null) {
                loadingEgg = egg;
                Node eggNode = egg.node();
                StackPane.setAlignment(eggNode, Pos.BOTTOM_RIGHT);
                StackPane.setMargin(eggNode, new Insets(0, 30, 26, 0));
                wrapper.getChildren().add(eggNode);
            }
        }
        return wrapper;
    }

    /**
     * Shows the spinning logo immediately, then loads the landing FXML on a
     * worker thread so the loader keeps spinning instead of freezing.
     */
    private static void openLandingFromAuth(String file) {
        if (landingLoadInFlight || landingLoaderOverlay != null) {
            return;
        }
        showLandingLoader();
        Parent cached = CACHE.get("menu");
        if (cached != null) {
            swap(cached, "menu");
            return;
        }
        landingLoadInFlight = true;
        Thread worker = new Thread(() -> {
            try {
                java.net.URL resource = Navigator.class.getResource("/fxml/MainApp/" + file);
                if (resource == null) {
                    throw new IllegalStateException("Missing FXML resource /fxml/MainApp/" + file);
                }
                FXMLLoader loader = new FXMLLoader(resource);
                Parent root = loader.load();
                Object controller = loader.getController();
                Platform.runLater(() -> finishLandingLoad(root, controller));
            } catch (Throwable error) {
                Platform.runLater(() -> {
                    landingLoadInFlight = false;
                    removeLandingLoader();
                    error.printStackTrace();
                });
            }
        }, "guessit-landing-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private static void finishLandingLoad(Parent root, Object controller) {
        landingLoadInFlight = false;
        if (!isAuth(currentKey) || stage == null || stage.getScene() == null) {
            if (controller instanceof PageLifecycle lifecycle) {
                safeDispose(lifecycle);
            }
            removeLandingLoader();
            return;
        }
        CACHE.put("menu", root);
        if (controller instanceof PageLifecycle lifecycle) {
            LIFECYCLES.put("menu", lifecycle);
        }
        swap(root, "menu");
    }

    private static void showLandingLoader() {
        StackPane overlay = new StackPane();
        overlay.getStyleClass().add("landing-loader-overlay");
        overlay.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        overlay.setPickOnBounds(true);

        Region scrim = new Region();
        scrim.getStyleClass().add("landing-loader-scrim");
        scrim.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        Node graphic;
        ImageView logo = new ImageView(Branding.logo());
        if (logo.getImage() != null) {
            logo.setFitWidth(54);
            logo.setFitHeight(54);
            logo.setPreserveRatio(true);
            logo.setSmooth(true);
            logo.getStyleClass().add("page-loader-logo");
            RotateTransition spin = new RotateTransition(Duration.millis(1100), logo);
            spin.setByAngle(360);
            spin.setCycleCount(RotateTransition.INDEFINITE);
            spin.setInterpolator(Interpolator.LINEAR);
            spin.play();
            landingLoaderSpin = spin;
            graphic = logo;
        } else {
            ProgressIndicator spinner = new ProgressIndicator();
            spinner.setPrefSize(34, 34);
            spinner.setMaxSize(34, 34);
            spinner.getStyleClass().add("page-loader-spinner");
            graphic = spinner;
        }

        Label label = new Label("Loading");
        label.getStyleClass().add("page-loader-label");
        VBox card = new VBox(10, graphic, label);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().add("landing-loader-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        landingLoaderScrim = scrim;
        landingLoaderCard = card;
        overlay.getChildren().addAll(scrim, card);
        landingLoaderOverlay = overlay;
        if (stage != null && stage.getScene() != null
                && stage.getScene().getRoot() instanceof StackPane root) {
            root.getChildren().add(overlay);
        }
    }

    private static void attachLandingLoader(StackPane wrapper) {
        if (landingLoaderOverlay == null) {
            return;
        }
        if (landingLoaderOverlay.getParent() instanceof Pane parent) {
            parent.getChildren().remove(landingLoaderOverlay);
        }
        wrapper.getChildren().add(landingLoaderOverlay);
    }

    /** Landing is taking over: drop the dim layer fast, let the flower finish spinning. */
    private static void fadeOutLandingLoader() {
        if (landingLoaderOverlay == null) {
            return;
        }
        landingLoaderOverlay.setMouseTransparent(true);
        if (landingLoaderScrim != null) {
            FadeTransition scrimFade = new FadeTransition(Duration.millis(180), landingLoaderScrim);
            scrimFade.setFromValue(landingLoaderScrim.getOpacity());
            scrimFade.setToValue(0);
            scrimFade.setInterpolator(Interpolator.EASE_OUT);
            scrimFade.play();
        }
        if (landingLoaderCard != null) {
            FadeTransition cardFade = new FadeTransition(Duration.millis(280), landingLoaderCard);
            cardFade.setFromValue(landingLoaderCard.getOpacity());
            cardFade.setToValue(0);
            cardFade.setDelay(Duration.millis(320));
            cardFade.setInterpolator(Interpolator.EASE_OUT);
            cardFade.setOnFinished(event -> {
                landingLoaderHide = null;
                removeLandingLoader();
            });
            landingLoaderHide = cardFade;
            cardFade.play();
        } else {
            removeLandingLoader();
        }
    }

    private static void removeLandingLoader() {
        if (landingLoaderHide != null) {
            landingLoaderHide.stop();
            landingLoaderHide = null;
        }
        if (landingLoaderSpin != null) {
            landingLoaderSpin.stop();
            landingLoaderSpin = null;
        }
        if (landingLoaderOverlay != null
                && landingLoaderOverlay.getParent() instanceof Pane parent) {
            parent.getChildren().remove(landingLoaderOverlay);
        }
        landingLoaderOverlay = null;
        landingLoaderCard = null;
        landingLoaderScrim = null;
    }

    /**
     * Lays the cached auth page over the landing page while the sign-in
     * transition runs. The trailer already lives on the landing page, so the
     * auth layer's own opaque surfaces are cleared to let it show through.
     */
    private static void prepareAuthOverlay(StackPane wrapper) {
        if (authHost == null || authHost.root == null) {
            return;
        }
        Parent root = authHost.root;
        if (root.getParent() instanceof Pane previousParent) {
            previousParent.getChildren().remove(root);
        }
        authOverlayWrapper = wrapper;
        authOverlayRootStyle = root.getStyle() == null ? "" : root.getStyle();
        authOverlayBackdropStyle = authHost.authBackdrop.getStyle() == null
                ? "" : authHost.authBackdrop.getStyle();
        // The landing scene root carries the player palette; pin the auth
        // subtree to its own login palette so the ticket keeps its colours
        // while it slides out.
        PlayerTheme.applyLogin(root);
        String loginStyle = root.getStyle() == null ? "" : root.getStyle();
        root.setStyle(loginStyle + " -fx-background-color: transparent;");
        authHost.authBackdrop.setStyle("-fx-background-color: transparent;");
        root.setMouseTransparent(true);
        if (root instanceof Region region) {
            region.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        }
        if (authHost.authTicket != null) {
            authHost.authTicket.setTranslateY(0);
            authHost.authTicket.setOpacity(1);
        }
        if (authHost.authScrim != null) {
            authHost.authScrim.setOpacity(1);
        }
        if (authHost.authStars != null) {
            authHost.authStars.setOpacity(1);
        }
        wrapper.getChildren().add(root);
    }

    /** Ticket slides off the bottom, stars/scrim fade, landing animates in. */
    private static void playAuthToLanding(StackPane wrapper) {
        if (authHost == null || authOverlayWrapper != wrapper) {
            return;
        }
        List<Animation> parts = new ArrayList<>();
        Node ticket = authHost.authTicket;
        if (ticket != null) {
            double height = wrapper.getHeight() > 0 ? wrapper.getHeight()
                    : (wrapper.getScene() != null && wrapper.getScene().getHeight() > 0
                            ? wrapper.getScene().getHeight() : 860);
            TranslateTransition drop = new TranslateTransition(Duration.millis(420), ticket);
            drop.setFromY(0);
            // Always travel a full viewport plus margin so the box is fully
            // gone before cleanup, at any window size.
            drop.setToY(height + 80);
            drop.setInterpolator(Interpolator.EASE_IN);
            parts.add(drop);
        }
        if (authHost.authScrim != null) {
            parts.add(fadeOut(authHost.authScrim, 280));
        }
        if (authHost.authStars != null) {
            parts.add(fadeOut(authHost.authStars, 300));
        }
        // Easter egg rises into place from the bottom edge.
        if (loadingEgg != null) {
            Node egg = loadingEgg.node();
            egg.setTranslateY(110);
            egg.setOpacity(0);
            TranslateTransition rise = new TranslateTransition(Duration.millis(380), egg);
            rise.setFromY(110);
            rise.setToY(0);
            rise.setDelay(Duration.millis(160));
            rise.setInterpolator(Interpolator.EASE_OUT);
            parts.add(rise);
            FadeTransition eggFade = new FadeTransition(Duration.millis(240), egg);
            eggFade.setFromValue(0);
            eggFade.setToValue(1);
            eggFade.setDelay(Duration.millis(160));
            eggFade.setInterpolator(Interpolator.EASE_OUT);
            parts.add(eggFade);
        }
        if (parts.isEmpty()) {
            cleanupAuthOverlay();
            return;
        }
        ParallelTransition exit = new ParallelTransition(parts.toArray(new Animation[0]));
        exit.setOnFinished(event -> {
            authToLandingTransition = null;
            cleanupAuthOverlay();
        });
        authToLandingTransition = exit;
        exit.play();
    }

    private static FadeTransition fadeOut(Node node, double millis) {
        FadeTransition fade = new FadeTransition(Duration.millis(millis), node);
        fade.setFromValue(1);
        fade.setToValue(0);
        fade.setInterpolator(Interpolator.EASE_OUT);
        return fade;
    }

    /** Removes the auth overlay and puts the cached page back as it was. */
    private static void cleanupAuthOverlay() {
        if (authHost != null && authHost.root != null) {
            Parent root = authHost.root;
            if (root.getParent() instanceof Pane parent) {
                parent.getChildren().remove(root);
            }
            root.setStyle(authOverlayRootStyle);
            root.setMouseTransparent(false);
            if (authHost.authBackdrop != null) {
                authHost.authBackdrop.setStyle(authOverlayBackdropStyle);
            }
            if (authHost.authTicket != null) {
                authHost.authTicket.setTranslateY(0);
                authHost.authTicket.setOpacity(1);
            }
            if (authHost.authScrim != null) {
                authHost.authScrim.setOpacity(1);
            }
            if (authHost.authStars != null) {
                authHost.authStars.setOpacity(1);
            }
        }
        authOverlayWrapper = null;
        authOverlayRootStyle = "";
        authOverlayBackdropStyle = "";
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
        fade.setOnFinished(event -> {
            transition.getChildren().remove(loadingLayer);
            if (loaderSpin != null) {
                loaderSpin.stop();
                loaderSpin = null;
            }
        });
        loaderTransition = new SequentialTransition(
                new PauseTransition(Duration.millis(140)), fade);
        loaderTransition.play();
    }

    private static void stopLoadingEgg() {
        if (loadingEgg != null) {
            loadingEgg.stop();
            loadingEgg = null;
        }
    }

    private static void stopTransitions() {
        removeFlowerLoader();
        stopLoadingEgg();
        if (authToLandingTransition != null) {
            authToLandingTransition.stop();
            authToLandingTransition = null;
        }
        if (authOverlayWrapper != null) {
            cleanupAuthOverlay();
        }
        if (pageTransition != null) {
            pageTransition.stop();
            pageTransition = null;
        }
        if (loaderTransition != null) {
            loaderTransition.stop();
            loaderTransition = null;
        }
        if (loaderSpin != null) {
            loaderSpin.stop();
            loaderSpin = null;
        }
        if (authHost != null) {
            authHost.stopAnimations();
        }
    }

    private static void applyTheme(Scene scene) {
        Theme.apply(scene);
    }

    private static final class AuthHost {
        private final Parent root;
        private final StackPane formHost = new StackPane();
        private final Node loginForm;
        private final Node registerForm;
        private final StackPane authBackdrop;
        private final Label signInTab;
        private final Label registerTab;
        private final Node authTicket;
        private final Node authScrim;
        private final Node authStars;
        private final DoubleProperty tabPosition = new SimpleDoubleProperty();
        private Timeline tabAnimation;
        private FadeTransition formAnimation;
        private boolean registerMode;

        private AuthHost(FXMLLoader loginLoader, FXMLLoader registerLoader,
                         StackPane loginRoot) {
            root = loginRoot;
            authBackdrop = node(loginLoader, "posterStage", StackPane.class);
            VBox loginPanel = node(loginLoader, "authPanel", VBox.class);
            VBox registerPanel = node(registerLoader, "authPanel", VBox.class);
            GridPane tabs = node(loginLoader, "authTabs", GridPane.class);
            loginForm = node(loginLoader, "authForm", VBox.class);
            registerForm = node(registerLoader, "authForm", VBox.class);
            signInTab = node(loginLoader, "signInTab", Label.class);
            registerTab = node(loginLoader, "registerTab", Label.class);
            authTicket = node(loginLoader, "authTicket", Node.class);
            authScrim = node(loginLoader, "authScrim", Node.class);
            authStars = FallingStars.find(loginRoot);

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
            indicator.getStyleClass().add("auth-tab-indicator");
            indicator.setMouseTransparent(true);
            indicator.setMinHeight(46);
            indicator.setPrefHeight(46);
            indicator.setMaxHeight(46);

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
                StackPane loginRoot = loginLoader.load();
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
            signInTab.setStyle(register ? "" : "-fx-text-fill: #EDE0FF;");
            registerTab.setStyle(register ? "-fx-text-fill: #EDE0FF;" : "");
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