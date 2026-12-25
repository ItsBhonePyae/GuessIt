package MainApp.controller;

import MainApp.dao.CatalogDao;
import MainApp.model.Movie;
import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.Icons;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.PageLifecycle;
import MainApp.util.Skeleton;
import MainApp.util.Session;
import MainApp.util.TrailerBackground;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.concurrent.Task;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Song lobby (idle screen): mirrors the movie lobby with a drifting wall of
 * track artwork behind the hero, plus the shared History and How-to-play
 * experiences.
 */
public class SongLobbyController implements PageLifecycle {

    private static final double POSTER_WIDTH = 180;
    private static final double POSTER_HEIGHT = 270;
    private static final double POSTER_GAP = 14;
    private static final double POSTER_RADIUS = 14;
    private static final int MIN_ROWS = 3;

    private static final String[] POSTER_TONES = {
            "poster-a", "poster-b", "poster-c", "poster-d", "poster-e",
            "poster-f", "poster-g", "poster-h", "poster-i", "poster-j"
    };

    /** One track tile: title and artist tag for the drifting wall. */
    private static final String[][] TRACKS = {
            {"BLINDING LIGHTS", "THE WEEKND"},
            {"SHAPE OF YOU", "ED SHEERAN"},
            {"BOHEMIAN RHAPSODY", "QUEEN"},
            {"LEVITATING", "DUA LIPA"},
            {"BAD GUY", "BILLIE EILISH"},
            {"CINEMA", "BENNY BENASSI"},
            {"TUM HI HO", "ARIJIT SINGH"},
            {"KAL HO NAA HO", "SHANKAR"},
            {"LAGA CHUNARI", "SHREYA GHOSHAL"},
            {"PERFECT", "ED SHEERAN"},
            {"STAY", "THE KID LAROI"},
            {"AS IT WAS", "HARRY STYLES"},
            {"SUNFLOWER", "POST MALONE & SWAE LEE"}
    };

    @FXML private StackPane lobbyRoot;
    @FXML private StackPane stage;
    @FXML private VBox posterWall;
    @FXML private VBox heroPanel;
    @FXML private Label kickerLabel;
    @FXML private Label headingLabel;
    @FXML private Label subtitleLabel;
    @FXML private HBox ctaRow;
    @FXML private Label libraryNote;
    @FXML private Label statusLabel;
    @FXML private StackPane posterStage;
    @FXML private VBox quickNav;
    @FXML private Button quickSingleplayer;
    @FXML private Button quickHistory;
    @FXML private VBox quickSingleplayerLabels;
    @FXML private VBox quickHistoryLabels;
    @FXML private ImageView topBrandLogo;
    @FXML private Button navSingleplayer;
    @FXML private Button navMultiplayer;
    @FXML private Button navParty;
    @FXML private Button btnAccount;
    @FXML private StackPane accountAvatar;
    @FXML private Label lblAccountName;
    @FXML private Label lblAccountLevel;
    @FXML private Button btnNotifications;
    @FXML private Circle notificationDot;
    @FXML private Button btnSetting;
    @FXML private Button homeButton;
    @FXML private Button playButton;
    @FXML private VBox historyPage;
    @FXML private ScrollPane historyScroll;
    @FXML private HBox historyCards;
    @FXML private Label historyEmptyLabel;
    @FXML private StackPane historyDetail;
    @FXML private VBox historyDetailRounds;
    @FXML private Label historyDetailTitle;
    @FXML private Label historyDetailSubtitle;
    private final List<Node> posters = new ArrayList<>();
    private final List<Animation> introAnimations = new ArrayList<>();
    private final List<Timeline> rowDrifts = new ArrayList<>();
    private final PauseTransition rebuildDelay = new PauseTransition(Duration.millis(160));
    private Skeleton.Shine libraryNoteShine;

    /** The trailer video is the backdrop now, so the poster wall stays dormant. */
    private final boolean videoBackdrop = true;

    /** Quick-nav geometry: collapsed icon pill vs expanded full box. */
    private static final double QUICK_COLLAPSED = 60;
    private static final double QUICK_EXPANDED = 226;
    private final Map<Button, Timeline> quickHoverTimelines = new HashMap<>();
    private final List<Animation> quickNavAnimations = new ArrayList<>();
    private Timeline historyAnim;

    private boolean introPlayed;
    private boolean historyOpen;
    private LobbyHistory historyView;
    private Button activeQuick;
    private boolean pageVisible = true;
    private boolean disposed;
    private PlayerTopBar topBar;
    private Task<List<Movie>> libraryTask;
    private int libraryToken;
    private ChangeListener<Number> rebuildWidthListener;
    private ChangeListener<Number> rebuildHeightListener;
    private ChangeListener<Number> heroWidthListener;
    private EventHandler<KeyEvent> escapeHandler;
    private ChangeListener<Scene> shortcutSceneListener;
    private Scene shortcutScene;

    @FXML
    void initialize() {
        TrailerBackground.attach(posterStage);
        topBar = PlayerTopBar.install(lobbyRoot, new PlayerTopBar.Parts(
                topBrandLogo, navSingleplayer, navMultiplayer, navParty,
                btnAccount, accountAvatar, lblAccountName, lblAccountLevel,
                btnNotifications, notificationDot, btnSetting, homeButton),
                this::home);
        historyView = new LobbyHistory(historyScroll, historyCards, historyEmptyLabel,
                historyDetail, historyDetailRounds, historyDetailTitle, historyDetailSubtitle,
                "song");
        posterWall.setFillWidth(false);
        clipQuickBoxes();
        attachQuickHover();
        setQuickActive(quickSingleplayer, true);
        expandQuick(quickSingleplayer, quickSingleplayerLabels, true);
        clipStage();
        installResizeHandling();
        playIntro();
        animateQuickNavIn();
        loadLibrary();
        installShortcuts();
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        TrailerBackground.attach(posterStage);
        if (topBar != null) {
            topBar.onPageShown();
        }
        attachShortcutFilter();
        applyResponsiveHero();
        animateQuickNavIn();
        rebuildWall();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        detachShortcutFilter();
        stopIntroAnimations();
        stopDrifts();
        stopQuickAnimations();
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
        }
        rebuildDelay.stop();
        posterWall.getChildren().clear();
        posters.clear();
        setHistoryOpen(false);
        if (historyView != null) {
            historyView.onPageHidden();
        }
        if (topBar != null) {
            topBar.onPageHidden();
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        libraryToken++;
        if (libraryTask != null) {
            libraryTask.cancel();
            libraryTask = null;
        }
        if (stage != null) {
            if (rebuildWidthListener != null) {
                stage.widthProperty().removeListener(rebuildWidthListener);
            }
            if (rebuildHeightListener != null) {
                stage.heightProperty().removeListener(rebuildHeightListener);
            }
            if (heroWidthListener != null) {
                stage.widthProperty().removeListener(heroWidthListener);
            }
        }
        if (lobbyRoot != null && shortcutSceneListener != null) {
            lobbyRoot.sceneProperty().removeListener(shortcutSceneListener);
        }
        detachShortcutFilter();
        shortcutSceneListener = null;
        escapeHandler = null;
        if (historyView != null) {
            historyView.dispose();
            historyView = null;
        }
        stopQuickAnimations();
        posterWall.getChildren().clear();
        posters.clear();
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

    /* =========================================================== library */

    private void loadLibrary() {
        final int token = ++libraryToken;
        showLibraryNoteSkeleton();
        if (libraryTask != null) {
            libraryTask.cancel();
        }
        Task<List<Movie>> task = new Task<>() {
            @Override
            protected List<Movie> call() throws Exception {
                return CatalogDao.movies("song", 24);
            }
        };
        libraryTask = task;
        task.setOnSucceeded(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            List<Movie> songs = task.getValue() == null ? List.of() : task.getValue();
            int count = songs.size();
            clearLibraryNoteSkeleton(count == 0
                    ? "No playable songs yet — add songs in the admin console to play."
                    : count + (count == 1 ? " playable song" : " playable songs")
                            + "  ·  5 rounds  ·  60 seconds per round");
            playButton.setDisable(count == 0);
            statusLabel.setText("");
        });
        task.setOnFailed(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            statusLabel.setText("Could not reach the library — showing the lobby preview.");
            clearLibraryNoteSkeleton("5 rounds  ·  60 seconds per round");
        });
        Thread worker = new Thread(task, "guessit-song-lobby");
        worker.setDaemon(true);
        worker.start();
    }

    private void showLibraryNoteSkeleton() {
        if (libraryNote == null) {
            return;
        }
        disposeLibraryNoteShine();
        StackPane holder = new StackPane(Skeleton.fill());
        holder.setMinSize(250, 14);
        holder.setPrefSize(250, 14);
        holder.setMaxSize(250, 14);
        libraryNote.setText("");
        libraryNote.setGraphic(holder);
        libraryNoteShine = Skeleton.shine(holder);
    }

    private void clearLibraryNoteSkeleton(String text) {
        disposeLibraryNoteShine();
        if (libraryNote != null) {
            libraryNote.setGraphic(null);
            libraryNote.setText(text);
        }
    }

    private void disposeLibraryNoteShine() {
        if (libraryNoteShine != null) {
            libraryNoteShine.dispose();
            libraryNoteShine = null;
        }
    }
    /* ========================================================= poster wall */

    /** Rebuilds the drifting rows to exactly cover the current stage size.
     *  The trailer video replaces the poster wall, so the wall stays dormant. */
    private void rebuildWall() {
        if (videoBackdrop) {
            stopDrifts();
            posterWall.getChildren().clear();
            posters.clear();
            return;
        }
        double width = stage.getWidth();
        double height = stage.getHeight();
        if (width <= 1 || height <= 1) {
            return;
        }

        stopDrifts();
        posterWall.getChildren().clear();
        posters.clear();

        int rows = Math.max(MIN_ROWS,
                (int) Math.ceil((height + POSTER_GAP) / (POSTER_HEIGHT + POSTER_GAP)));
        int index = 0;
        for (int row = 0; row < rows; row++) {
            double amplitude = 58 + (row % 4) * 12;
            int count = (int) Math.ceil(
                    (width + amplitude * 2 + POSTER_WIDTH) / (POSTER_WIDTH + POSTER_GAP)) + 1;

            HBox rowBox = new HBox(POSTER_GAP);
            rowBox.getStyleClass().add("poster-row");
            rowBox.setAlignment(Pos.CENTER_LEFT);
            for (int column = 0; column < count; column++, index++) {
                rowBox.getChildren().add(createPoster(index, rowBox));
            }
            posterWall.getChildren().add(rowBox);

            double contentWidth = count * (POSTER_WIDTH + POSTER_GAP) - POSTER_GAP;
            double base = -(contentWidth - width) / 2;
            driftRow(rowBox, base, amplitude, 30 + (row % 3) * 6, 6 + row * 3,
                    row % 2 == 0 ? 1 : -1);
        }

        if (introPlayed) {
            for (Node card : posters) {
                card.setOpacity(1);
                card.setTranslateY(0);
                card.setScaleX(1);
                card.setScaleY(1);
            }
        } else {
            introPlayed = true;
            animateWall();
        }
    }

    /** One row, drifting slowly back and forth with its own phase and pace. */
    private void driftRow(HBox row, double base, double amplitude, double seconds,
                          double phase, int direction) {
        double from = base - direction * amplitude;
        double to = base + direction * amplitude;
        row.setTranslateX(from);

        Timeline drift = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(row.translateXProperty(), from)),
                new KeyFrame(Duration.seconds(seconds),
                        new KeyValue(row.translateXProperty(), to, Interpolator.EASE_BOTH)));
        drift.setAutoReverse(true);
        drift.setCycleCount(Animation.INDEFINITE);
        drift.play();
        drift.jumpTo(Duration.seconds(phase));

        // Hold still while the pointer is over the wall.
        row.setOnMouseEntered(event -> drift.pause());
        row.setOnMouseExited(event -> drift.play());
        rowDrifts.add(drift);
    }

    private StackPane createPoster(int index, HBox row) {
        String[] entry = TRACKS[index % TRACKS.length];

        StackPane card = new StackPane();
        card.getStyleClass().addAll("poster", "song-poster", POSTER_TONES[index % POSTER_TONES.length]);
        card.setMinSize(POSTER_WIDTH, POSTER_HEIGHT);
        card.setPrefSize(POSTER_WIDTH, POSTER_HEIGHT);
        card.setMaxSize(POSTER_WIDTH, POSTER_HEIGHT);

        Rectangle clip = new Rectangle(POSTER_WIDTH, POSTER_HEIGHT);
        clip.setArcWidth(POSTER_RADIUS * 2);
        clip.setArcHeight(POSTER_RADIUS * 2);
        card.setClip(clip);

        SVGPath note = new SVGPath();
        note.setContent("M9 18V5l12-2v13 M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0z "
                + "M21 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z");
        note.setScaleX(2.1);
        note.setScaleY(2.1);
        note.getStyleClass().add("poster-note");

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
        title.setMaxWidth(POSTER_WIDTH - 26);

        VBox meta = new VBox(2, tag, title);
        meta.setAlignment(Pos.BOTTOM_LEFT);
        meta.setPadding(new Insets(13));
        meta.setMouseTransparent(true);
        StackPane.setAlignment(meta, Pos.BOTTOM_LEFT);

        card.getChildren().addAll(note, scrim, number, meta);
        installHover(card, row);
        posters.add(card);
        return card;
    }

    private void installHover(StackPane card, HBox row) {
        ScaleTransition grow = new ScaleTransition(Duration.millis(190), card);
        grow.setInterpolator(Interpolator.EASE_OUT);
        TranslateTransition lift = new TranslateTransition(Duration.millis(190), card);
        lift.setInterpolator(Interpolator.EASE_OUT);

        card.setOnMouseEntered(event -> {
            card.setViewOrder(-1);
            row.setViewOrder(-1);
            grow.stop();
            lift.stop();
            grow.setToX(1.045);
            grow.setToY(1.045);
            lift.setToY(-8);
            grow.playFromStart();
            lift.playFromStart();
        });
        card.setOnMouseExited(event -> {
            grow.stop();
            lift.stop();
            grow.setToX(1);
            grow.setToY(1);
            lift.setToY(0);
            grow.setOnFinished(done -> {
                if (!card.isHover()) {
                    card.setViewOrder(0);
                    row.setViewOrder(0);
                }
            });
            grow.playFromStart();
            lift.playFromStart();
        });
    }

    /* ======================================================== responsive */

    private void installResizeHandling() {
        rebuildDelay.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            rebuildWall();
            applyResponsiveHero();
        });
        rebuildWidthListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                rebuildDelay.playFromStart();
            }
        };
        rebuildHeightListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                rebuildDelay.playFromStart();
            }
        };
        heroWidthListener = (observable, oldValue, newValue) -> {
            if (pageVisible && !disposed) {
                applyResponsiveHero();
            }
        };
        stage.widthProperty().addListener(rebuildWidthListener);
        stage.heightProperty().addListener(rebuildHeightListener);
        stage.widthProperty().addListener(heroWidthListener);
        javafx.application.Platform.runLater(() -> {
            if (!disposed && pageVisible) {
                applyResponsiveHero();
            }
        });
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
        Node[] hero = {kickerLabel, headingLabel, subtitleLabel, ctaRow, libraryNote};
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

    private void animateWall() {
        for (int i = 0; i < posters.size(); i++) {
            Node card = posters.get(i);
            card.setOpacity(0);
            card.setTranslateY(26);
            card.setScaleX(0.95);
            card.setScaleY(0.95);

            FadeTransition fade = new FadeTransition(Duration.millis(420), card);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);

            TranslateTransition rise = new TranslateTransition(Duration.millis(460), card);
            rise.setFromY(26);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);

            ScaleTransition settle = new ScaleTransition(Duration.millis(460), card);
            settle.setFromX(0.95);
            settle.setFromY(0.95);
            settle.setToX(1);
            settle.setToY(1);
            settle.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition step = new ParallelTransition(fade, rise, settle);
            step.setDelay(Duration.millis(90L + i * 18L));
            step.setOnFinished(done -> {
                card.setOpacity(1);
                card.setTranslateY(0);
                card.setScaleX(1);
                card.setScaleY(1);
            });
            introAnimations.add(step);
            step.play();
        }
    }

    private void stopDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.stop();
        }
        rowDrifts.clear();
    }

    /** Holds the wall still while the history page covers it. */
    private void pauseDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.pause();
        }
    }

    private void resumeDrifts() {
        for (Timeline drift : rowDrifts) {
            drift.play();
        }
    }

    private void stopIntroAnimations() {
        for (Animation step : introAnimations) {
            step.stop();
        }
        introAnimations.clear();
        for (Node node : new Node[]{kickerLabel, headingLabel, subtitleLabel, ctaRow, libraryNote}) {
            if (node != null) {
                node.setOpacity(1);
                node.setTranslateY(0);
            }
        }
    }

    private void installShortcuts() {
        escapeHandler = event -> {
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
        shortcutSceneListener = (observable, oldScene, scene) -> {
            if (oldScene != null && escapeHandler != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            }
            shortcutScene = null;
            if (scene != null && pageVisible && escapeHandler != null) {
                scene.addEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
                shortcutScene = scene;
            }
        };
        lobbyRoot.sceneProperty().addListener(shortcutSceneListener);
        attachShortcutFilter();
    }

    private void attachShortcutFilter() {
        if (disposed || escapeHandler == null || lobbyRoot == null) {
            return;
        }
        Scene scene = lobbyRoot.getScene();
        if (scene != null && shortcutScene != scene) {
            detachShortcutFilter();
            scene.addEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
            shortcutScene = scene;
        }
    }

    private void detachShortcutFilter() {
        if (shortcutScene != null && escapeHandler != null) {
            shortcutScene.removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
        }
        if (lobbyRoot != null && lobbyRoot.getScene() != null && escapeHandler != null) {
            lobbyRoot.getScene().removeEventFilter(KeyEvent.KEY_PRESSED, escapeHandler);
        }
        shortcutScene = null;
    }

    /* ============================================================= actions */

    @FXML
    void play() {
        // The Singleplayer entry doubles as "back to the lobby" while History is open.
        if (historyOpen) {
            showSingleplayer();
            return;
        }
        GameHost.openSetup("song");
    }

    @FXML
    void howTo() {
        HowToPlay.start("song");
    }

    @FXML
    void history() {
        setQuickActive(quickSingleplayer, false);
        setQuickActive(quickHistory, true);
        setHistoryOpen(true);
        if (historyView != null) {
            historyView.open();
        }
    }

    @FXML
    void showSingleplayer() {
        if (historyOpen) {
            setHistoryOpen(false);
        }
        setQuickActive(quickSingleplayer, true);
        setQuickActive(quickHistory, false);
    }

    @FXML
    void closeHistoryDetail() {
        if (historyView != null) {
            historyView.closeDetail();
        }
    }

    private void setHistoryOpen(boolean open) {
        historyOpen = open;
        heroPanel.setVisible(!open);
        heroPanel.setManaged(!open);
        statusLabel.setVisible(!open);

        if (open) {
            pauseDrifts();
        } else {
            resumeDrifts();
        }
        animateHistory(open);
    }

    private void animateHistory(boolean open) {
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
        }
        if (open) {
            historyPage.setVisible(true);
            historyPage.setManaged(true);
            historyPage.setOpacity(1);
            double from = -Math.max(historyPage.getWidth(), 760);
            historyPage.setTranslateX(from);
            historyAnim = new Timeline(new KeyFrame(Duration.millis(300),
                    new KeyValue(historyPage.translateXProperty(), 0, Interpolator.EASE_OUT)));
            historyAnim.setOnFinished(event -> historyPage.setTranslateX(0));
            historyAnim.play();
        } else {
            double to = -Math.max(historyPage.getWidth(), 760);
            historyAnim = new Timeline(new KeyFrame(Duration.millis(260),
                    new KeyValue(historyPage.translateXProperty(), to, Interpolator.EASE_IN)));
            historyAnim.setOnFinished(event -> {
                historyPage.setTranslateX(0);
                historyPage.setVisible(false);
                historyPage.setManaged(false);
            });
            historyAnim.play();
        }
    }

    private void showLobby() {
        setHistoryOpen(false);
    }

    private static void setQuickActive(Button box, boolean active) {
        if (box == null) {
            return;
        }
        box.getStyleClass().removeAll("quick-box", "quick-box-active");
        box.getStyleClass().add(active ? "quick-box-active" : "quick-box");
    }

    private void clipQuickBoxes() {
        for (Button box : new Button[]{quickSingleplayer, quickHistory}) {
            if (box == null) {
                continue;
            }
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(box.widthProperty());
            clip.heightProperty().bind(box.heightProperty());
            box.setClip(clip);
        }
    }

    private void attachQuickHover() {
        hoverQuick(quickSingleplayer, quickSingleplayerLabels, () -> activeQuick == quickSingleplayer);
        hoverQuick(quickHistory, quickHistoryLabels, () -> activeQuick == quickHistory);
    }

    private void hoverQuick(Button box, VBox labels, BooleanSupplier isActive) {
        if (box == null || labels == null) {
            return;
        }
        box.setOnMouseEntered(event -> expandQuick(box, labels, false));
        box.setOnMouseExited(event -> {
            if (!isActive.getAsBoolean()) {
                collapseQuick(box, labels);
            }
        });
    }

    private void expandQuick(Button box, VBox labels, boolean keep) {
        if (box == null) {
            return;
        }
        stopQuickTimeline(box);
        labels.setOpacity(keep ? 1 : labels.getOpacity());
        Timeline expand = new Timeline(new KeyFrame(Duration.millis(keep ? 0 : 170),
                new KeyValue(box.prefWidthProperty(), QUICK_EXPANDED, Interpolator.EASE_OUT)));
        quickHoverTimelines.put(box, expand);
        expand.play();
    }

    private void collapseQuick(Button box, VBox labels) {
        if (box == null) {
            return;
        }
        stopQuickTimeline(box);
        labels.setOpacity(0);
        Timeline collapse = new Timeline(new KeyFrame(Duration.millis(160),
                new KeyValue(box.prefWidthProperty(), QUICK_COLLAPSED, Interpolator.EASE_OUT)));
        quickHoverTimelines.put(box, collapse);
        collapse.play();
    }

    private void stopQuickTimeline(Button box) {
        Timeline existing = quickHoverTimelines.get(box);
        if (existing != null) {
            existing.stop();
        }
    }

    private void stopQuickAnimations() {
        for (Timeline timeline : quickHoverTimelines.values()) {
            timeline.stop();
        }
        quickHoverTimelines.clear();
        for (Animation animation : quickNavAnimations) {
            animation.stop();
        }
        quickNavAnimations.clear();
        for (Node node : new Node[]{quickSingleplayer, quickHistory}) {
            if (node != null) {
                node.setTranslateX(0);
                node.setOpacity(1);
            }
        }
    }

    private void animateQuickNavIn() {
        if (quickNav == null) {
            return;
        }
        stopQuickAnimations();
        Node[] boxes = {quickSingleplayer, quickHistory};
        for (int i = 0; i < boxes.length; i++) {
            Node box = boxes[i];
            box.setTranslateX(-380);
            box.setOpacity(0);
            FadeTransition fade = new FadeTransition(Duration.millis(320), box);
            fade.setFromValue(0);
            fade.setToValue(1);
            TranslateTransition slide = new TranslateTransition(Duration.millis(420), box);
            slide.setFromX(-380);
            slide.setToX(0);
            slide.setInterpolator(Interpolator.EASE_OUT);
            ParallelTransition step = new ParallelTransition(fade, slide);
            step.setDelay(Duration.millis(90L * i));
            step.setOnFinished(done -> {
                box.setTranslateX(0);
                box.setOpacity(1);
            });
            quickNavAnimations.add(step);
            step.play();
        }
    }

    private void animateQuickNavOut(Runnable after) {
        if (quickNav == null) {
            after.run();
            return;
        }
        ParallelTransition all = new ParallelTransition();
        for (Node box : new Node[]{quickSingleplayer, quickHistory}) {
            if (box == null) {
                continue;
            }
            TranslateTransition slide = new TranslateTransition(Duration.millis(300), box);
            slide.setToX(-420);
            slide.setInterpolator(Interpolator.EASE_IN);
            all.getChildren().add(slide);
        }
        all.setOnFinished(event -> after.run());
        all.play();
    }

    @FXML
    void home() {
        animateQuickNavOut(() -> Navigator.go("menu"));
    }
}
