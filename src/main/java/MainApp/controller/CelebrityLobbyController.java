package MainApp.controller;

import MainApp.dao.CatalogDao;
import MainApp.model.Celebrity;
import MainApp.util.AuthLogout;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.PageLifecycle;
import MainApp.util.Session;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import javafx.util.Duration;

import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Celebrity lobby (idle screen): a ring of real posters orbits a centred
 * ellipse behind the hero. Only the three posters on the front arc are visible;
 * the middle one is the biggest. Layout follows {@code View/MoviePlayerDemo.fxml},
 * palette follows {@code actualapp/fxml_view/Movie.fxml}.
 */
public class CelebrityLobbyController implements PageLifecycle {

    private static final String POSTER_DIR = "/assets/Celebrity posters/";

    // Poster geometry: 3:4 portrait (width : height), height = half of the lobby stage.
    private static final double POSTER_ASPECT_RATIO = 3.0 / 4.0;
    private static final double POSTER_SIZE_RATIO = 0.58;

    // Elliptical ring: all posters sit on one ellipse and cycle through the front.
    private static final double RING_SPEED = 0.15;          // radians per second
    private static final double RING_A_RATIO = 0.50;        // horizontal radius / stage width
    private static final double RING_SIDE_SHRINK = 0.18;    // scale lost at the sides
    // More than four posters stay on screen; neighbours overlap and fade out.
    private static final double RING_VISIBLE_SPAN = 3.0;
    // How many ring positions it takes for a leaving poster to fade out.
    private static final double RING_FADE_SPAN = 1.0;

    private static final String[] POSTER_TONES = {
            "poster-a", "poster-b", "poster-c", "poster-d", "poster-e",
            "poster-f", "poster-g", "poster-h", "poster-i", "poster-j"
    };

    /** One entry: title, genre tag, poster file in assets/the movie posters. */
    private static final String[][] POSTERS = {
            {"BlackPink", "KPOP", "BlackPink.jpg"},
            {"Bruno Mars", "Singer", "BrunoMars.jpg"},
            {"Dwayne Johnson", "Actor", "DwayneJohnson.jpg"},
            {"Heath Ledger", "Actor", "Joker.jpg"},
            {"Justin Bieber", "Singer", "JustinBieber.jpg"},
            {"Kanye West", "Singer", "KanyeWest.jpg"},
            {"Marilyn Monroe", "Actor", "MarilynMonroe.jpg"},
            {"MeganFox", "Model", "MeganFox.jpg"},
            {"Michale Jackson", "Singer", "MichaleJackson.jpg"},
            {"Rihanna", "Singer", "Rihanna.jpg"},
            {"Taylor Swift", "Singer", "TaylorSwift.jpg"},
            {"TheWeekend", "Singer", "TheWeeknd.jpg"},
            {"Travis Scott", "Singer", "TravisScott.jpg"}
    };

    @FXML private StackPane lobbyRoot;
    @FXML private StackPane stage;
    @FXML private Pane posterWall;
    @FXML private VBox heroPanel;
    @FXML private Label topNote;
    @FXML private Label kickerLabel;
    @FXML private Label headingLabel;
    @FXML private Label subtitleLabel;
    @FXML private HBox ctaRow;
    @FXML private Label libraryNote;
    @FXML private Label statusLabel;
    @FXML private Label lblRounds;
    @FXML private Label lblUser;
    @FXML private Label lblUserMeta;
    @FXML private Label avatarLetter;
    @FXML private Label lblLogout;
    @FXML private Button playButton;
    @FXML private Button singleplayerButton;
    @FXML private Button historyButton;
    @FXML private VBox historyPage;
    @FXML private ScrollPane historyScroll;
    @FXML private HBox historyCards;
    @FXML private Label historyEmptyLabel;
    @FXML private StackPane historyDetail;
    @FXML private VBox historyDetailRounds;
    @FXML private Label historyDetailTitle;
    @FXML private Label historyDetailSubtitle;
    private final List<Animation> introAnimations = new ArrayList<>();
    // Every poster of the ring, in ring order.
    private final List<StackPane> ringCards = new ArrayList<>();
    // Current poster size, recomputed from the stage on every rebuild.
    private double posterWidth = 180;
    private double posterHeight = 240;
    private final Map<String, Image> imageCache = new HashMap<>();
    private final PauseTransition rebuildDelay = new PauseTransition(Duration.millis(160));

    private AnimationTimer ringTimer;
    private long ringLastNanos;
    private double ringPhase;
    private boolean ringPaused;
    private boolean introPlayed;
    private boolean historyOpen;
    private LobbyHistory historyView;
    private boolean disposed;

    @FXML
    void initialize() {
        applySession();
        historyView = new LobbyHistory(historyScroll, historyCards, historyEmptyLabel,
                historyDetail, historyDetailRounds, historyDetailTitle, historyDetailSubtitle,
                "celebrity");
        lblRounds.setText("5 rounds  ·  60 sec");
        clipStage();
        installResizeHandling();
        playIntro();
        loadLibrary();
        installShortcuts();
    }

    /* ========================================================= lifecycle */

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        if (ringCards.isEmpty()) {
            rebuildWall();
        } else {
            startRing();
        }
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        stopRing();
        rebuildDelay.stop();
        setHistoryOpen(false);
        if (historyView != null) {
            historyView.onPageHidden();
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        for (Animation animation : introAnimations) {
            animation.stop();
        }
        introAnimations.clear();
        if (historyView != null) {
            historyView.dispose();
            historyView = null;
        }
        if (posterWall != null) {
            posterWall.getChildren().clear();
        }
        ringCards.clear();
        imageCache.clear();
    }

    /** Keeps the oversized poster wall from bleeding over the rail. */
    private void clipStage() {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(stage.widthProperty());
        clip.heightProperty().bind(stage.heightProperty());
        stage.setClip(clip);
        stage.setMinSize(0, 0);
        lobbyRoot.setMinSize(0, 0);
    }

    /* ===================================================== session / rail */

    private void applySession() {
        String name = Session.displayName();
        topNote.setText(Session.signedIn()
                ? "Signed in as " + name : "Playing as guest");
        lblUser.setText(name);
        avatarLetter.setText(name.isBlank()
                ? "G" : name.substring(0, 1).toUpperCase(Locale.ROOT));

        if (!Session.signedIn()) {
            lblUserMeta.setText("Guest pass");
            lblLogout.setText("Sign in");
        } else if (Session.isAdmin()) {
            lblUserMeta.setText("Administrator");
            lblLogout.setText("Log out");
        } else {
            lblUserMeta.setText("GuessIt player");
            lblLogout.setText("Log out");
        }
    }

    /* =========================================================== library */

    private void loadLibrary() {
        Task<List<Celebrity>> task = new Task<>() {
            @Override
            protected List<Celebrity> call() throws Exception {
                return CatalogDao.celebrities("celebrity", 24);
            }
        };
        task.setOnSucceeded(event -> {
            List<Celebrity> celebrities = task.getValue() == null ? List.of() : task.getValue();
            int count = celebrities.size();
            libraryNote.setText(count == 0
                    ? "The library is empty — add contents in the admin console to play."
                    : count + (count == 1 ? " playable round" : " playable round")
                    + "  ·  5 rounds  ·  60 seconds per round");
            playButton.setDisable(count == 0);
            statusLabel.setText("");
        });
        task.setOnFailed(event -> {
            statusLabel.setText("Could not reach the library — showing the lobby preview.");
            libraryNote.setText("5 rounds  ·  60 seconds per round");
        });
        Thread worker = new Thread(task, "guessit-celebrity-lobby");
        worker.setDaemon(true);
        worker.start();
    }

    /* ========================================================= poster wall */

    /** Rebuilds the elliptical poster ring at the current stage size. */
    private void rebuildWall() {
        if (disposed) {
            return;
        }
        double width = stage.getWidth();
        double height = stage.getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }

        stopRing();
        posterWall.getChildren().clear();
        ringCards.clear();

        // Poster: 3:4 ratio, half of the stage height (the rest of the width follows).
        posterHeight = height * POSTER_SIZE_RATIO;
        posterWidth = posterHeight * POSTER_ASPECT_RATIO;

        // One card per celebrity; they all share the ring.
        for (int i = 0; i < POSTERS.length; i++) {
            StackPane card = createPoster(i);
            posterWall.getChildren().add(card);
            ringCards.add(card);
        }

        if (introPlayed) {
            layoutRing();
        } else {
            introPlayed = true;
            posterWall.setOpacity(0);
            FadeTransition fade = new FadeTransition(Duration.millis(600), posterWall);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.play();
        }
        startRing();
    }

    /**
     * Advances the ring every frame. An AnimationTimer gives the smoothest
     * motion: positions are recomputed continuously from the elapsed time, so
     * there are no keyframe jumps or restarts.
     */
    private void startRing() {
        if (ringTimer == null) {
            ringTimer = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    if (ringLastNanos == 0) {
                        ringLastNanos = now;
                        return;
                    }
                    double dt = Math.min(0.05, (now - ringLastNanos) / 1e9);
                    ringLastNanos = now;
                    if (!ringPaused) {
                        ringPhase += RING_SPEED * dt;
                        layoutRing();
                    }
                }
            };
            ringTimer.start();
        }
        ringLastNanos = 0;
        layoutRing();
    }

    /** Places every poster on the arc and fades the ones leaving the window. */
    private void layoutRing() {
        double width = posterWall.getWidth();
        double height = posterWall.getHeight();
        if (width <= 1 || height <= 1 || ringCards.isEmpty()) {
            return;
        }

        double centerX = width / 2;
        // Vertical centering never changes while the ring turns: set it once per layout.
        double topY = height / 2 - posterHeight / 2;
        double radiusX = width * RING_A_RATIO;
        double step = 2 * Math.PI / ringCards.size();

        for (int i = 0; i < ringCards.size(); i++) {
            StackPane card = ringCards.get(i);
            double angle = ringPhase + i * step;
            double sin = Math.sin(angle);
            double depth = Math.cos(angle);        // 1 = exactly in front

            // Distance from the front, in ring steps. Several cards stay inside
            // the window and fade out smoothly as they leave it.
            double wrapped = Math.abs(wrapAngle(angle));
            double t = clamp((RING_VISIBLE_SPAN * step - wrapped) / (RING_FADE_SPAN * step), 0, 1);
            double opacity = t * t * (3 - 2 * t);   // smoothstep

            // Hidden cards cost nothing: no property writes, no rendering.
            if (opacity <= 0.02) {
                if (card.isVisible()) {
                    card.setVisible(false);
                }
                continue;
            }
            if (!card.isVisible()) {
                card.setVisible(true);
            }

            // Arc across the stage, vertically centred: only x follows the ellipse.
            card.setTranslateX(centerX + radiusX * sin - posterWidth / 2);
            card.setTranslateY(topY);

            // Slightly smaller toward the sides, like a ring seen almost edge-on.
            double scale = 1 - RING_SIDE_SHRINK * Math.abs(sin);
            card.setScaleX(scale);
            card.setScaleY(scale);

            // Front poster drawn on top of its neighbours.
            card.setViewOrder(-depth);

            if (card.getOpacity() != opacity) {
                card.setOpacity(opacity);
            }
        }
    }

    /** Wraps an angle to [-PI, PI]. */
    private static double wrapAngle(double angle) {
        double wrapped = angle % (2 * Math.PI);
        if (wrapped > Math.PI) {
            wrapped -= 2 * Math.PI;
        } else if (wrapped < -Math.PI) {
            wrapped += 2 * Math.PI;
        }
        return wrapped;
    }

    private StackPane createPoster(int index) {
        String[] entry = POSTERS[index % POSTERS.length];

        StackPane card = new StackPane();
        card.getStyleClass().addAll("poster", POSTER_TONES[index % POSTER_TONES.length]);
        // The ring moves every card each frame; caching the card bitmap keeps
        // that cheap (the transform is applied to the cached image).
        card.setCache(true);
        card.setCacheHint(javafx.scene.CacheHint.SPEED);
        card.setMinSize(posterWidth, posterHeight);
        card.setPrefSize(posterWidth, posterHeight);
        card.setMaxSize(posterWidth, posterHeight);

        double radius = Math.max(12, posterWidth * 0.045);
        Rectangle clip = new Rectangle(posterWidth, posterHeight);
        clip.setArcWidth(radius * 2);
        clip.setArcHeight(radius * 2);
        card.setClip(clip);

        ImageView image = posterImage(entry[2], card);
        Region scrim = new Region();
        scrim.getStyleClass().add("poster-scrim");
        scrim.setMouseTransparent(true);

        Label number = new Label(String.format("%02d", index + 1));
        number.getStyleClass().add("poster-number");
        number.setMouseTransparent(true);
        StackPane.setAlignment(number, Pos.TOP_LEFT);
        StackPane.setMargin(number, new Insets(12, 0, 0, 13));

        Label tag = new Label(entry[1]);
        tag.getStyleClass().add("poster-tag");
        Label title = new Label(entry[0]);
        title.getStyleClass().add("poster-title");
        title.setWrapText(true);
        title.setMaxWidth(posterWidth - 26);

        VBox meta = new VBox(2, tag, title);
        meta.setAlignment(Pos.BOTTOM_LEFT);
        meta.setPadding(new Insets(13));
        meta.setMouseTransparent(true);
        StackPane.setAlignment(meta, Pos.BOTTOM_LEFT);

        card.getChildren().add(scrim);
        if (image != null) {
            card.getChildren().add(0, image);
        }
        card.getChildren().addAll(number, meta);
        installHover(card);
        return card;
    }

    /** Loads (and caches) one real poster, cover-fitted to the card. */
    private ImageView posterImage(String fileName, StackPane card) {
        // The decoded size depends on the poster size, so it is part of the key.
        String cacheKey = fileName + "@" + Math.round(posterWidth);
        Image image = imageCache.computeIfAbsent(cacheKey, key -> {
            URL url = MovieLobbyController.class.getResource(POSTER_DIR + fileName);
            if (url == null) {
                System.err.println("[GuessIt] Missing poster: " + POSTER_DIR + fileName);
                return null;
            }
            return new Image(url.toExternalForm(), posterWidth * 2, posterHeight * 2,
                    true, true, true);
        });
        if (image == null) {
            return null;
        }

        ImageView view = new ImageView(image);
        view.setManaged(false);
        view.setMouseTransparent(true);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        Runnable fit = () -> coverFit(view, image, posterWidth, posterHeight);
        image.widthProperty().addListener((observable, oldValue, newValue) -> fit.run());
        image.heightProperty().addListener((observable, oldValue, newValue) -> fit.run());
        fit.run();
        return view;
    }

    private static void coverFit(ImageView view, Image image, double width, double height) {
        double imageWidth = image.getWidth();
        double imageHeight = image.getHeight();
        if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) {
            return;
        }
        double scale = Math.max(width / imageWidth, height / imageHeight);
        double viewportWidth = width / scale;
        double viewportHeight = height / scale;
        view.setViewport(new Rectangle2D((imageWidth - viewportWidth) / 2,
                (imageHeight - viewportHeight) / 2, viewportWidth, viewportHeight));
        view.setFitWidth(width);
        view.setFitHeight(height);
    }

    private void installHover(StackPane card) {
        // Hover lives in the transforms list: the ring owns translateX/Y and
        // scaleX/Y every frame, so animating those properties directly would
        // fight it and make the motion jitter.
        Scale grow = new Scale(1, 1, posterWidth / 2, posterHeight / 2);
        Translate lift = new Translate(0, 0);
        card.getTransforms().addAll(grow, lift);

        Timeline enter = new Timeline(new KeyFrame(Duration.millis(190),
                new KeyValue(grow.xProperty(), 1.045, Interpolator.EASE_OUT),
                new KeyValue(grow.yProperty(), 1.045, Interpolator.EASE_OUT),
                new KeyValue(lift.yProperty(), -8, Interpolator.EASE_OUT)));
        Timeline exit = new Timeline(new KeyFrame(Duration.millis(190),
                new KeyValue(grow.xProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(grow.yProperty(), 1, Interpolator.EASE_OUT),
                new KeyValue(lift.yProperty(), 0, Interpolator.EASE_OUT)));

        card.setOnMouseEntered(event -> {
            exit.stop();
            enter.playFromStart();
        });
        card.setOnMouseExited(event -> {
            enter.stop();
            exit.playFromStart();
        });
    }

    /* ======================================================== responsive */

    private void installResizeHandling() {
        rebuildDelay.setOnFinished(event -> {
            rebuildWall();
            applyResponsiveHero();
        });
        stage.widthProperty().addListener((observable, oldValue, newValue) ->
                rebuildDelay.playFromStart());
        stage.heightProperty().addListener((observable, oldValue, newValue) ->
                rebuildDelay.playFromStart());
        stage.widthProperty().addListener((observable, oldValue, newValue) -> {
            applyResponsiveHero();
            topNote.setVisible(newValue.doubleValue() >= 1024);
            topNote.setManaged(newValue.doubleValue() >= 1024);
        });
        javafx.application.Platform.runLater(this::applyResponsiveHero);
    }

    /** Scales the hero type and spacing with the stage instead of clipping it. */
    private void applyResponsiveHero() {
        double width = stage.getWidth();
        if (width <= 1) {
            return;
        }
        double headingSize = clamp(width * 0.036, 30, 46);
        headingLabel.setStyle("-fx-font-size: " + Math.round(headingSize) + "px;");
        subtitleLabel.setStyle("-fx-font-size: "
                + Math.round(clamp(width * 0.0115, 12, 14)) + "px;");
        kickerLabel.setStyle("-fx-font-size: "
                + clamp(width * 0.0082, 9, 10.5) + "px;");

        boolean compact = width < 720;
        subtitleLabel.setVisible(!compact);
        subtitleLabel.setManaged(!compact);
        heroPanel.setPadding(new Insets(0, Math.round(clamp(width * 0.05, 26, 60)), 0,
                Math.round(clamp(width * 0.05, 26, 60))));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /* ========================================================== animations */

    private void playIntro() {
        Node[] hero = {topNote, kickerLabel, headingLabel, subtitleLabel, ctaRow, libraryNote};
        for (int i = 0; i < hero.length; i++) {
            Node node = hero[i];
            node.setOpacity(0);
            node.setTranslateY(16);

            FadeTransition fade = new FadeTransition(Duration.millis(320), node);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);

            TranslateTransition rise = new TranslateTransition(Duration.millis(360), node);
            rise.setFromY(16);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition step = new ParallelTransition(fade, rise);
            step.setDelay(Duration.millis(60L * i));
            step.setOnFinished(done -> {
                node.setOpacity(1);
                node.setTranslateY(0);
            });
            introAnimations.add(step);
            step.play();
        }
    }

    private void stopRing() {
        if (ringTimer != null) {
            ringTimer.stop();
            ringTimer = null;
        }
        ringLastNanos = 0;
        ringPaused = false;
    }

    /** Holds the ring still while the history page covers it. */
    private void pauseDrifts() {
        ringPaused = true;
    }

    private void resumeDrifts() {
        ringPaused = false;
        // Do not count the pause as one huge time step.
        ringLastNanos = 0;
    }

    private void installShortcuts() {
        EventHandler<KeyEvent> escape = event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (historyView != null && historyView.isDetailOpen()) {
                    historyView.closeDetail();
                } else if (historyOpen) {
                    showLobby();
                } else {
                    home();
                }
                event.consume();
            }
        };
        lobbyRoot.sceneProperty().addListener((observable, oldScene, scene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, escape);
            }
            if (scene != null) {
                scene.addEventFilter(KeyEvent.KEY_PRESSED, escape);
            }
        });
    }

    /* ============================================================= actions */

    @FXML
    void play() {
        // The Singleplayer entry doubles as "back to the lobby" while History is open.
        if (historyOpen) {
            showLobby();
            return;
        }
        // This lobby starts a celebrity match, not a movie one.
        GameHost.openSetup("celebrity");
    }

    @FXML
    void howTo() {
        // The celebrity tour demos PlayCelebrity, not the movie screen.
        HowToPlay.start("celebrity");
    }

    @FXML
    void history() {
        setHistoryOpen(true);
        if (historyView != null) {
            historyView.open();
        }
    }

    @FXML
    void closeHistoryDetail() {
        if (historyView != null) {
            historyView.closeDetail();
        }
    }

    /** Shows the history page over the hero; the table body is filled later. */
    private void setHistoryOpen(boolean open) {
        historyOpen = open;
        historyPage.setVisible(open);
        historyPage.setManaged(open);
        heroPanel.setVisible(!open);
        heroPanel.setManaged(!open);
        statusLabel.setVisible(!open);

        setNavActive(singleplayerButton, !open);
        setNavActive(historyButton, open);

        // The opaque history page hides the wall, so its drift can rest.
        if (open) {
            pauseDrifts();
        } else {
            resumeDrifts();
        }

        if (open) {
            FadeTransition fade = new FadeTransition(Duration.millis(180), historyPage);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.play();
        }
    }

    private void showLobby() {
        setHistoryOpen(false);
    }

    private static void setNavActive(Button button, boolean active) {
        if (button == null) {
            return;
        }
        button.getStyleClass().removeAll("nav-item", "nav-item-active");
        button.getStyleClass().add(active ? "nav-item-active" : "nav-item");
        if (button.getGraphic() instanceof SVGPath icon) {
            icon.getStyleClass().removeAll("icon-nav", "icon-nav-gold");
            icon.getStyleClass().add(active ? "icon-nav-gold" : "icon-nav");
        }
    }

    @FXML
    void home() {
        Navigator.go("menu");
    }

    @FXML
    void settings() {
        if (!Session.signedIn()) {
            info("Sign in to manage account settings.");
            return;
        }
        SettingsDialog.show();
    }

    @FXML
    void notifications() {
        info("No new notifications right now.");
    }

    @FXML
    void openProfile() {
        if (!Session.signedIn()) {
            info("Sign in to open your player profile.");
            return;
        }
        ProfileDialog.show();
    }

    @FXML
    void logout() {
        if (!Session.signedIn()) {
            Navigator.clear("login");
            Navigator.go("login");
            return;
        }
        AuthLogout.run();
        Navigator.clear("menu");
        Navigator.clear("movie");
        Navigator.clear("celebrity");
        Navigator.go("login");
    }

    private void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }
}
