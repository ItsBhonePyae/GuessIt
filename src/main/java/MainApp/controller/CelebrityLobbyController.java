package MainApp.controller;

import MainApp.dao.CatalogDao;
import MainApp.model.Celebrity;
import MainApp.util.Navigator;
import MainApp.util.PageLifecycle;
import MainApp.util.TrailerBackground;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.value.ChangeListener;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Celebrity lobby: the same chrome as the movie and song lobbies (shared top
 * bar, left quick-nav boxes, elliptical poster ring over the trailer video,
 * and a long game-mode pill with How to play / Play).
 */
public class CelebrityLobbyController implements PageLifecycle {

    private static final String POSTER_DIR = "/assets/Celebrity posters/";

    /** One entry: title, genre tag, poster file in assets/Celebrity posters. */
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
    @FXML private StackPane posterStage;
    @FXML private Pane posterWall;
    @FXML private VBox heroPanel;
    @FXML private Label kickerLabel;
    @FXML private HBox ctaRow;
    @FXML private Label statusLabel;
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
    @FXML private ImageView topCoinIcon;
    @FXML private Label lblCoinBalance;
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

    private final List<Animation> introAnimations = new ArrayList<>();
    private final PauseTransition rebuildDelay = new PauseTransition(Duration.millis(160));
    private LobbyPosterRing posterRing;

    private static final double QUICK_COLLAPSED = 60;
    private static final double QUICK_EXPANDED = 226;
    private final Map<Button, Timeline> quickHoverTimelines = new HashMap<>();
    private final List<Animation> quickNavAnimations = new ArrayList<>();
    private Animation historyAnim;
    private Animation pageOutAnim;

    private boolean historyOpen;
    private LobbyHistory historyView;
    private boolean pageVisible = true;
    private boolean disposed;
    private PlayerTopBar topBar;
    private Task<List<Celebrity>> libraryTask;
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
                topCoinIcon, lblCoinBalance,
                btnNotifications, notificationDot, btnSetting, homeButton),
                this::home);
        historyView = new LobbyHistory(historyScroll, historyCards, historyEmptyLabel,
                historyDetail, historyDetailRounds, historyDetailTitle, historyDetailSubtitle,
                "celebrity");
        List<LobbyPosterRing.Item> items = new ArrayList<>();
        for (String[] entry : POSTERS) {
            items.add(new LobbyPosterRing.Item(entry[0], POSTER_DIR + entry[2]));
        }
        posterRing = new LobbyPosterRing(posterWall, items);
        clipQuickBoxes();
        attachQuickHover();
        setQuickActive(quickSingleplayer, true);
        clipStage();
        installResizeHandling();
        playPageIntro();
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
        if (posterRing != null) {
            posterRing.onShown();
        }
        playPageIntro();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        detachShortcutFilter();
        stopPageOut();
        stopIntroAnimations();
        stopQuickAnimations();
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
        }
        rebuildDelay.stop();
        if (posterRing != null) {
            posterRing.onHidden();
        }
        resetHistory();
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
        if (posterRing != null) {
            posterRing.dispose();
            posterRing = null;
        }
    }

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
        if (libraryTask != null) {
            libraryTask.cancel();
        }
        Task<List<Celebrity>> task = new Task<>() {
            @Override
            protected List<Celebrity> call() throws Exception {
                return CatalogDao.celebrities("celebrity", 24);
            }
        };
        libraryTask = task;
        task.setOnSucceeded(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            List<Celebrity> celebrities = task.getValue() == null ? List.of() : task.getValue();
            int count = celebrities.size();
            playButton.setDisable(count == 0);
            statusLabel.setText(count == 0
                    ? "The library is empty - add contents in the admin console to play."
                    : "");
        });
        task.setOnFailed(event -> {
            if (token != libraryToken || disposed) {
                return;
            }
            libraryTask = null;
            statusLabel.setText("Could not reach the library - showing the lobby preview.");
        });
        Thread worker = new Thread(task, "guessit-celebrity-lobby");
        worker.setDaemon(true);
        worker.start();
    }

    /* ======================================================== responsive */

    private void installResizeHandling() {
        rebuildDelay.setOnFinished(event -> {
            if (disposed || !pageVisible) {
                return;
            }
            if (posterRing != null) {
                posterRing.rebuild();
            }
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

    private void applyResponsiveHero() {
        double width = stage.getWidth();
        if (width <= 1) {
            return;
        }
        if (heroPanel != null) {
            heroPanel.setMaxWidth(Math.max(420, Math.min(1180, width - 64)));
        }
    }

    /* ========================================================== animations */

    /**
     * Entrance choreography: the poster ring slides in from the left, the
     * game-mode pill rises from the bottom, and the quick-nav boxes slide in
     * from the left one after another.
     */
    private void playPageIntro() {
        stopPageOut();
        stopIntroAnimations();
        stopQuickAnimations();

        if (posterWall != null) {
            double distance = ringSlideDistance();
            posterWall.setTranslateX(-distance);
            Timeline ringSlide = new Timeline(new KeyFrame(Duration.millis(950),
                    new KeyValue(posterWall.translateXProperty(), 0, Interpolator.EASE_OUT)));
            ringSlide.setOnFinished(event -> posterWall.setTranslateX(0));
            introAnimations.add(ringSlide);
            ringSlide.play();
        }

        if (heroPanel != null) {
            double from = 160;
            heroPanel.setOpacity(0);
            heroPanel.setTranslateY(from);

            FadeTransition fade = new FadeTransition(Duration.millis(460), heroPanel);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);

            TranslateTransition rise = new TranslateTransition(Duration.millis(760), heroPanel);
            rise.setFromY(from);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);

            ParallelTransition step = new ParallelTransition(fade, rise);
            step.setDelay(Duration.millis(120));
            step.setOnFinished(done -> {
                heroPanel.setOpacity(1);
                heroPanel.setTranslateY(0);
            });
            introAnimations.add(step);
            step.play();
        }

        animateQuickNavIn();
    }

    private void stopIntroAnimations() {
        for (Animation step : introAnimations) {
            step.stop();
        }
        introAnimations.clear();
        if (heroPanel != null) {
            heroPanel.setOpacity(1);
            heroPanel.setTranslateY(0);
        }
        if (posterWall != null) {
            posterWall.setTranslateX(0);
            posterWall.setOpacity(1);
        }
    }

    private double ringSlideDistance() {
        double width = stage != null ? stage.getWidth() : 0;
        return width > 1 ? width + 140 : 1200;
    }

    /** Exit choreography: quick boxes and ring slide out left, pill drops down. */
    private void playPageOut(Runnable after) {
        if (pageOutAnim != null) {
            return;
        }
        stopIntroAnimations();
        stopQuickAnimations();
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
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
        if (heroPanel != null) {
            TranslateTransition sink = new TranslateTransition(Duration.millis(320), heroPanel);
            sink.setToY(160);
            sink.setInterpolator(Interpolator.EASE_IN);
            FadeTransition fade = new FadeTransition(Duration.millis(280), heroPanel);
            fade.setToValue(0);
            all.getChildren().addAll(sink, fade);
        }
        if (posterWall != null) {
            TranslateTransition ringOut = new TranslateTransition(Duration.millis(360), posterWall);
            ringOut.setToX(-ringSlideDistance());
            ringOut.setInterpolator(Interpolator.EASE_IN);
            all.getChildren().add(ringOut);
        }
        if (historyScroll != null
                && (historyOpen || (historyPage != null && historyPage.isVisible()))) {
            Timeline historyOut = new Timeline(new KeyFrame(Duration.millis(320),
                    new KeyValue(historyScroll.translateXProperty(), historySlideDistance(),
                            Interpolator.EASE_IN)));
            all.getChildren().add(historyOut);
            if (historyPage != null) {
                FadeTransition pageFade = new FadeTransition(Duration.millis(320), historyPage);
                pageFade.setToValue(0);
                all.getChildren().add(pageFade);
            }
            if (historyDetail != null && historyDetail.isVisible()) {
                FadeTransition detailFade = new FadeTransition(Duration.millis(240), historyDetail);
                detailFade.setToValue(0);
                all.getChildren().add(detailFade);
            }
        }
        pageOutAnim = all;
        all.setOnFinished(event -> {
            pageOutAnim = null;
            after.run();
        });
        all.play();
    }

    private void stopPageOut() {
        if (pageOutAnim != null) {
            pageOutAnim.stop();
            pageOutAnim = null;
        }
    }

    private void pauseDrifts() {
        if (posterRing != null) {
            posterRing.pause();
        }
    }

    private void resumeDrifts() {
        if (posterRing != null) {
            posterRing.resume();
        }
    }

    private void installShortcuts() {
        escapeHandler = event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                if (historyView != null && historyView.isDetailOpen()) {
                    historyView.closeDetail();
                    event.consume();
                } else if (historyOpen) {
                    showLobby();
                    event.consume();
                }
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
        if (historyOpen) {
            showSingleplayer();
            return;
        }
        GameHost.openSetup("celebrity");
    }

    @FXML
    void howTo() {
        HowToPlay.start("celebrity");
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
        if (historyOpen == open) {
            return;
        }
        historyOpen = open;
        if (open) {
            pauseDrifts();
        }
        animateHistory(open);
    }

    /**
     * Opening history slides the lobby content out (ring to the left, pill to
     * the bottom, status text fades) while the left quick-nav boxes stay put;
     * only the history cards rail then slides in from the right. Closing
     * reverses it: cards slide out to the right, lobby content returns.
     */
    private void animateHistory(boolean open) {
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
        }
        if (open) {
            TranslateTransition ringOut = new TranslateTransition(Duration.millis(320), posterWall);
            ringOut.setToX(-ringSlideDistance());
            ringOut.setInterpolator(Interpolator.EASE_IN);

            TranslateTransition pillOut = new TranslateTransition(Duration.millis(320), heroPanel);
            pillOut.setToY(160);
            pillOut.setInterpolator(Interpolator.EASE_IN);
            FadeTransition pillFade = new FadeTransition(Duration.millis(260), heroPanel);
            pillFade.setToValue(0);

            FadeTransition statusFade = new FadeTransition(Duration.millis(200), statusLabel);
            statusFade.setToValue(0);

            ParallelTransition lobbyOut = new ParallelTransition(ringOut, pillOut, pillFade, statusFade);
            lobbyOut.setOnFinished(event -> {
                hideLobbyForHistory();
                historyPage.setTranslateX(0);
                historyPage.setOpacity(1);
                historyPage.setVisible(true);
                historyPage.setManaged(true);
                historyScroll.setTranslateX(historySlideDistance());
                Timeline cardsIn = new Timeline(new KeyFrame(Duration.millis(520),
                        new KeyValue(historyScroll.translateXProperty(), 0, Interpolator.EASE_OUT)));
                cardsIn.setOnFinished(done -> historyScroll.setTranslateX(0));
                historyAnim = cardsIn;
                cardsIn.play();
            });
            historyAnim = lobbyOut;
            lobbyOut.play();
        } else {
            Timeline cardsOut = new Timeline(new KeyFrame(Duration.millis(320),
                    new KeyValue(historyScroll.translateXProperty(), historySlideDistance(),
                            Interpolator.EASE_IN)));
            cardsOut.setOnFinished(event -> {
                historyScroll.setTranslateX(0);
                historyPage.setTranslateX(0);
                historyPage.setVisible(false);
                historyPage.setManaged(false);
                showLobbyForHistory();
            });
            historyAnim = cardsOut;
            cardsOut.play();
        }
    }

    private double historySlideDistance() {
        double width = stage != null ? stage.getWidth() : 0;
        return width > 1 ? width * 0.75 : 900;
    }

    private void hideLobbyForHistory() {
        // Keep the pill managed (just invisible) so the bottom region keeps
        // its height and the left quick-nav boxes stay in the same place.
        if (heroPanel != null) {
            heroPanel.setVisible(false);
        }
        if (statusLabel != null) {
            statusLabel.setVisible(false);
        }
        // The ring has finished sliding out; hide it so no poster shows
        // behind the history cards while they slide in.
        if (posterWall != null) {
            posterWall.setVisible(false);
        }
    }

    private void showLobbyForHistory() {
        if (heroPanel != null) {
            heroPanel.setVisible(true);
            heroPanel.setOpacity(0);
            heroPanel.setTranslateY(160);
        }
        if (posterWall != null) {
            posterWall.setVisible(true);
            posterWall.setTranslateX(-ringSlideDistance());
        }
        if (statusLabel != null) {
            statusLabel.setVisible(true);
            statusLabel.setOpacity(0);
        }
        resumeDrifts();

        List<Animation> parts = new ArrayList<>();
        if (posterWall != null) {
            Timeline ringIn = new Timeline(new KeyFrame(Duration.millis(520),
                    new KeyValue(posterWall.translateXProperty(), 0, Interpolator.EASE_OUT)));
            ringIn.setOnFinished(done -> posterWall.setTranslateX(0));
            parts.add(ringIn);
        }
        if (heroPanel != null) {
            FadeTransition fade = new FadeTransition(Duration.millis(360), heroPanel);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            TranslateTransition rise = new TranslateTransition(Duration.millis(480), heroPanel);
            rise.setFromY(160);
            rise.setToY(0);
            rise.setInterpolator(Interpolator.EASE_OUT);
            ParallelTransition pillIn = new ParallelTransition(fade, rise);
            pillIn.setOnFinished(done -> {
                heroPanel.setOpacity(1);
                heroPanel.setTranslateY(0);
            });
            parts.add(pillIn);
        }
        if (statusLabel != null) {
            FadeTransition statusIn = new FadeTransition(Duration.millis(240), statusLabel);
            statusIn.setFromValue(0);
            statusIn.setToValue(1);
            parts.add(statusIn);
        }
        if (parts.isEmpty()) {
            return;
        }
        ParallelTransition lobbyIn = new ParallelTransition(parts.toArray(new Animation[0]));
        historyAnim = lobbyIn;
        lobbyIn.play();
    }

    /** Resets the history view without animating, used when the page is hidden. */
    private void resetHistory() {
        if (historyAnim != null) {
            historyAnim.stop();
            historyAnim = null;
        }
        historyOpen = false;
        if (historyScroll != null) {
            historyScroll.setTranslateX(0);
        }
        if (historyPage != null) {
            historyPage.setTranslateX(0);
            historyPage.setOpacity(1);
            historyPage.setVisible(false);
            historyPage.setManaged(false);
        }
        if (heroPanel != null) {
            heroPanel.setVisible(true);
            heroPanel.setOpacity(1);
            heroPanel.setTranslateY(0);
        }
        if (posterWall != null) {
            posterWall.setVisible(true);
            posterWall.setTranslateX(0);
        }
        if (statusLabel != null) {
            statusLabel.setVisible(true);
            statusLabel.setOpacity(1);
        }
    }

    private void showLobby() {
        setHistoryOpen(false);
    }

    private void setQuickActive(Button box, boolean active) {
        if (box == null) {
            return;
        }
        box.getStyleClass().removeAll("quick-box", "quick-box-active");
        box.getStyleClass().add(active ? "quick-box-active" : "quick-box");
    }

    /* ============================================== quick-box interactions */

    /** Clips each quick box so label text never spills while it is narrow. */
    private void clipQuickBoxes() {
        for (Button box : new Button[]{quickSingleplayer, quickHistory}) {
            if (box == null) {
                continue;
            }
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(box.widthProperty());
            clip.heightProperty().bind(box.heightProperty());
            clip.setArcWidth(32);
            clip.setArcHeight(32);
            box.setClip(clip);
        }
    }

    private void attachQuickHover() {
        hoverQuick(quickSingleplayer, quickSingleplayerLabels);
        hoverQuick(quickHistory, quickHistoryLabels);
    }

    private void hoverQuick(Button box, VBox labels) {
        if (box == null || labels == null) {
            return;
        }
        box.setOnMouseEntered(event -> expandQuick(box, labels, false));
        box.setOnMouseExited(event -> collapseQuick(box, labels));
    }

    private void expandQuick(Button box, VBox labels, boolean instant) {
        if (box == null) {
            return;
        }
        stopQuickTimeline(box);
        labels.setOpacity(1);
        Timeline expand = new Timeline(new KeyFrame(Duration.millis(instant ? 0 : 170),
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
            FadeTransition fade = new FadeTransition(Duration.millis(420), box);
            fade.setFromValue(0);
            fade.setToValue(1);
            TranslateTransition slide = new TranslateTransition(Duration.millis(720), box);
            slide.setFromX(-380);
            slide.setToX(0);
            slide.setInterpolator(Interpolator.EASE_OUT);
            ParallelTransition step = new ParallelTransition(fade, slide);
            step.setDelay(Duration.millis(120L * i));
            step.setOnFinished(done -> {
                box.setTranslateX(0);
                box.setOpacity(1);
            });
            quickNavAnimations.add(step);
            step.play();
        }
    }

    @FXML
    void home() {
        if (pageOutAnim != null) {
            return;
        }
        playPageOut(() -> Navigator.go("menu"));
    }
}
