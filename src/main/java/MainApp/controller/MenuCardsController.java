package MainApp.controller;

import MainApp.util.Navigator;
import MainApp.util.Skeleton;
import MainApp.util.PageLifecycle;
import MainApp.util.TrailerBackground;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.CacheHint;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Elastic three-card carousel, ported from Controller/MenuApp.java. */
public class MenuCardsController implements PageLifecycle {

    @FXML private StackPane menuRoot;
    @FXML private StackPane posterStage;
    @FXML private ImageView brandLogo;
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
    @FXML private HBox headerActions;
    @FXML private ScrollPane menuScroll;
    @FXML private HBox cardRow;
    @FXML private StackPane movieCard;
    @FXML private StackPane songCard;
    @FXML private StackPane celebrityCard;
    @FXML private Region dot1;
    @FXML private Region dot2;
    @FXML private Region dot3;

    private Timeline noticeTimeline;
    private Label activeNotice;
    private Node activeBox;
    private PlayerTopBar topBar;
    private ParallelTransition homeReveal;
    private Timeline homeRewind;
    private boolean rewinding;
    private boolean leavingToMenu;
    private boolean pageVisible = true;
    private boolean disposed;
    private final List<Skeleton.Shine> posterShines = new ArrayList<>();

    private static final double CARD_RADIUS = 18;
    private static final double MAX_CARD_WIDTH = 1000;
    private static final double MIN_CARD_WIDTH = 520;
    private static final double SIDE_PEEK = 120;
    private static final Interpolator REVEAL_EASE =
            Interpolator.SPLINE(0.22, 1.0, 0.36, 1.0);
    private static final double REVEAL_CAROUSEL_OFFSET = 420;
    private static final double REVEAL_ACTIONS_OFFSET = 36;
    private static final double REVEAL_HOME_OFFSET = 28;
    private static final double REVEAL_CAROUSEL_MS = 420;
    private static final double REVEAL_ACTIONS_MS = 320;
    private static final double REVEAL_HOME_DELAY_MS = 320;
    private static final double REVEAL_HOME_MS = 320;
    private static final String POSTER_DIR = "/assets/card posters/";
    private static final double WHEEL_PX_PER_NOTCH = 230;
    private static final double TRACKPAD_GAIN = 1.6;
    private static final double FLICK_GAIN = 1.3;
    private static final double MAX_FLICK_PX_PER_S = 9000;
    private static final double FRICTION = 3.0;
    // End-of-row feel: the pull past the first/last card stays short and firm
    // so the carousel answers the gesture immediately instead of stretching.
    private static final double EDGE_RESISTANCE = 0.40;
    private static final double OVERSCROLL_DIM = 70;
    // Raw pull limit; the rubber curve keeps it to roughly 50 px on screen.
    private static final double MAX_OVERPULL = 420;
    private static final double WHEEL_KICK_GAIN = 8;
    private static final double WHEEL_KICK_MAX = 2600;
    private static final double TRACK_TAU = 0.03;
    private static final double TRACK_IDLE_S = 0.07;
    // Near-critical spring: the row returns to the end stop in ~0.15 s.
    private static final double BOUNCE_K = 1100;
    private static final double BOUNCE_C = 60;
    private static final double FOLLOW_K = 700;
    private static final double FOLLOW_C = 53;
    private static final double DOT_MS = 260;
    private static final double DOT_IDLE_W = 6;
    private static final double DOT_ACTIVE_W = 26;
    private static final Color DOT_IDLE = Color.web("#6b6b6b");
    private static final Color DOT_HOVER = Color.web("#9a9a9a");
    private static final Color DOT_ACTIVE = Color.web("#ffcc17");
    private enum Mode { IDLE, DRAG, FLING, FOLLOW, TRACK }

    private List<StackPane> cards;
    private final Region[] dots = new Region[3];
    private DoubleProperty[] dotActive;
    private DoubleProperty[] dotHover;
    private Timeline[] dotActiveTimelines;
    private Timeline[] dotHoverTimelines;
    private final AnimationTimer physics = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (physicsLastNanos == 0) {
                physicsLastNanos = now;
                return;
            }
            double dt = Math.min(0.033, (now - physicsLastNanos) / 1e9);
            physicsLastNanos = now;
            stepPhysics(dt);
        }
    };

    private Mode mode = Mode.IDLE;
    private double pos;
    private double velocity;
    private double target;
    private double trackTarget;
    private long physicsLastNanos;
    private long lastTrackNanos;
    private boolean loopRunning;
    private double lastDragX;
    private long lastDragNanos;
    private int page;
    private double cardWidth = MAX_CARD_WIDTH;
    private double sideMargin = 140;
    private double pressSceneX = Double.NaN;
    private double pressSceneY = Double.NaN;
    private boolean pressPending;
    private double pressX;

    @FXML
    void initialize() {
        topBar = PlayerTopBar.install(menuRoot, new PlayerTopBar.Parts(
                brandLogo, navSingleplayer, navMultiplayer, navParty,
                btnAccount, accountAvatar, lblAccountName, lblAccountLevel,
                topCoinIcon, lblCoinBalance,
                btnNotifications, notificationDot, btnSetting, homeButton),
                this::goHome);
        if (scroll() == null || row() == null) {
            return;
        }
        cards = List.of(movieCard, songCard, celebrityCard);
        scroll().setPannable(false);
        scroll().setFitToHeight(true);
        scroll().addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            pressSceneX = e.getSceneX();
            pressSceneY = e.getSceneY();
            if (e.getButton() == MouseButton.PRIMARY) {
                // A press is not a drag yet: waiting for movement keeps a
                // simple click from stopping or shifting the carousel.
                pressPending = true;
                pressX = e.getSceneX();
            }
        });
        scroll().addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (mode == Mode.DRAG) {
                drag(e);
            } else if (pressPending && Math.abs(e.getSceneX() - pressX) > 4) {
                beginDrag(e);
                drag(e);
            }
        });
        scroll().addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            pressPending = false;
            if (mode == Mode.DRAG) endDrag();
        });
        // The row is moved with translateX, so the ScrollPane itself must
        // never scroll (e.g. to reveal a focused card) or the cards jump.
        scroll().hvalueProperty().addListener((o, old, value) -> {
            if (value.doubleValue() != 0) scroll().setHvalue(0);
        });
        scroll().vvalueProperty().addListener((o, old, value) -> {
            if (value.doubleValue() != 0) scroll().setVvalue(0);
        });
        scroll().addEventFilter(ScrollEvent.SCROLL, e -> {
            e.consume();
            double max = maxScroll();
            if (max <= 0) return;

            double delta = Math.abs(e.getDeltaX()) > Math.abs(e.getDeltaY())
                    ? e.getDeltaX() : e.getDeltaY();
            if (delta == 0) return;

            boolean textUnits = e.getTextDeltaYUnits()
                    != ScrollEvent.VerticalTextScrollUnits.NONE
                    || e.getTextDeltaXUnits()
                    != ScrollEvent.HorizontalTextScrollUnits.NONE;
            boolean wheelNotch = !e.isInertia() && e.getTouchCount() == 0
                    && (textUnits || (Math.abs(delta) >= 40 && delta % 40 == 0));
            if (wheelNotch) {
                double base = mode == Mode.FOLLOW ? target : pos;
                double want = base - (delta / 40.0) * WHEEL_PX_PER_NOTCH;
                followTo(want);
                double excess = want - target;
                if (excess != 0) {
                    double kick = Math.signum(excess)
                            * Math.min(Math.abs(excess) * WHEEL_KICK_GAIN, WHEEL_KICK_MAX);
                    velocity = clamp(velocity + kick, -3200, 3200);
                }
            } else {
                double base = mode == Mode.TRACK ? trackTarget : pos;
                if (mode != Mode.TRACK) {
                    velocity = 0;
                    mode = Mode.TRACK;
                }
                trackTarget = clamp(base - delta * TRACKPAD_GAIN,
                        -MAX_OVERPULL, max + MAX_OVERPULL);
                lastTrackNanos = System.nanoTime();
                startLoop();
            }
        });
        scroll().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.RIGHT) {
                goTo(page + 1, true);
                e.consume();
            } else if (e.getCode() == KeyCode.LEFT) {
                goTo(page - 1, true);
                e.consume();
            }
        });
        scroll().viewportBoundsProperty().addListener(
                (o, oldBounds, newBounds) -> applyLayout());

        setUpCard(movieCard, 0, "hollywood-sign.png");
        setUpCard(songCard, 1,
                "beautiful-shot-live-concert-performance-with-yellow-light-show-big-crowd-cheering.jpg");
        setUpCard(celebrityCard, 2, "michael-jackson-concert.png");

        dots[0] = dot1; dots[1] = dot2; dots[2] = dot3;
        setUpDots();
        page = 0;
        updateDots(false);
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        leavingToMenu = false;
        // Every visit from the landing page starts the carousel on the first
        // card instead of resuming on whichever card was opened last.
        stopMotion();
        rewinding = false;
        pos = 0;
        target = 0;
        velocity = 0;
        page = 0;
        if (cards != null) {
            for (StackPane card : cards) {
                card.setCache(true);
                card.setCacheHint(CacheHint.SPEED);
            }
        }
        TrailerBackground.attach(posterStage);
        for (Skeleton.Shine shine : posterShines) {
            shine.play();
        }
        applyLayout();
        applyPosition();
        if (dotActive != null) {
            updateDots(false);
        }
        if (topBar != null) {
            topBar.onPageShown();
        }
        revealPageFromRight();
    }

    /**
     * Returns to the landing page: rewinds the carousel to the start first
     * (quickly), then slides it out to the right.
     */
    private void goHome() {
        if (leavingToMenu) {
            return;
        }
        leavingToMenu = true;
        stopHomeReveal();
        if (menuScroll == null) {
            Navigator.go("menu");
            return;
        }
        stopMotion();
        if (Math.abs(pos) > 1) {
            rewinding = true;
            DoubleProperty scrollPos = new SimpleDoubleProperty(pos);
            scrollPos.addListener((obs, old, value) -> {
                pos = value.doubleValue();
                applyPosition();
            });
            homeRewind = new Timeline(new KeyFrame(Duration.millis(200),
                    new KeyValue(scrollPos, 0, Interpolator.EASE_OUT)));
            homeRewind.setOnFinished(event -> {
                homeRewind = null;
                rewinding = false;
                page = 0;
                updateDots(false);
                slideOutToMenu();
            });
            homeRewind.play();
        } else {
            slideOutToMenu();
        }
    }

    private void slideOutToMenu() {
        TranslateTransition carousel = new TranslateTransition(Duration.millis(240), menuScroll);
        carousel.setFromX(menuScroll.getTranslateX());
        carousel.setToX(420);
        carousel.setInterpolator(Interpolator.EASE_IN);

        Node actions = headerActions != null ? headerActions : homeButton;
        List<Animation> parts = new ArrayList<>();
        parts.add(carousel);
        if (actions != null) {
            TranslateTransition actionsSlide =
                    new TranslateTransition(Duration.millis(220), actions);
            actionsSlide.setFromX(actions.getTranslateX());
            actionsSlide.setToX(36);
            actionsSlide.setInterpolator(Interpolator.EASE_IN);
            FadeTransition actionsFade = new FadeTransition(Duration.millis(200), actions);
            actionsFade.setFromValue(actions.getOpacity());
            actionsFade.setToValue(0);
            parts.add(actionsSlide);
            parts.add(actionsFade);
        }
        homeReveal = new ParallelTransition(parts.toArray(new Animation[0]));
        homeReveal.setOnFinished(event -> {
            homeReveal = null;
            Navigator.go("menu");
        });
        homeReveal.play();
    }

    /**
     * Slides the card carousel and header actions in from the right, then
     * brings the home button in after them.
     */
    private void revealPageFromRight() {
        stopHomeReveal();
        boolean fromLanding = "menu".equals(Navigator.previousKey());
        if (menuScroll == null) {
            return;
        }
        if (!fromLanding) {
            resetRevealNodes();
            return;
        }

        menuScroll.setTranslateX(REVEAL_CAROUSEL_OFFSET);
        TranslateTransition carousel = new TranslateTransition(
                Duration.millis(REVEAL_CAROUSEL_MS), menuScroll);
        carousel.setFromX(REVEAL_CAROUSEL_OFFSET);
        carousel.setToX(0);
        carousel.setInterpolator(REVEAL_EASE);

        List<Animation> parts = new ArrayList<>();
        parts.add(carousel);

        List<Node> actions = new ArrayList<>();
        if (headerActions != null) {
            for (Node child : headerActions.getChildren()) {
                if (child != homeButton) {
                    actions.add(child);
                }
            }
        }
        int index = 0;
        for (Node action : actions) {
            action.setOpacity(0);
            action.setTranslateX(REVEAL_ACTIONS_OFFSET);
            Duration delay = Duration.millis(16L * index++);
            TranslateTransition slide =
                    new TranslateTransition(Duration.millis(REVEAL_ACTIONS_MS), action);
            slide.setFromX(REVEAL_ACTIONS_OFFSET);
            slide.setToX(0);
            slide.setInterpolator(REVEAL_EASE);
            slide.setDelay(delay);
            FadeTransition fade =
                    new FadeTransition(Duration.millis(REVEAL_ACTIONS_MS - 60), action);
            fade.setFromValue(0);
            fade.setToValue(1);
            fade.setInterpolator(Interpolator.EASE_OUT);
            fade.setDelay(delay);
            parts.add(slide);
            parts.add(fade);
        }

        if (homeButton != null) {
            homeButton.setOpacity(0);
            homeButton.setTranslateX(REVEAL_HOME_OFFSET);
            Duration delay = Duration.millis(REVEAL_HOME_DELAY_MS);
            TranslateTransition homeSlide =
                    new TranslateTransition(Duration.millis(REVEAL_HOME_MS), homeButton);
            homeSlide.setFromX(REVEAL_HOME_OFFSET);
            homeSlide.setToX(0);
            homeSlide.setInterpolator(REVEAL_EASE);
            homeSlide.setDelay(delay);
            FadeTransition homeFade =
                    new FadeTransition(Duration.millis(REVEAL_HOME_MS - 60), homeButton);
            homeFade.setFromValue(0);
            homeFade.setToValue(1);
            homeFade.setInterpolator(Interpolator.EASE_OUT);
            homeFade.setDelay(delay);
            parts.add(homeSlide);
            parts.add(homeFade);
        }

        homeReveal = new ParallelTransition(parts.toArray(new Animation[0]));
        homeReveal.setOnFinished(event -> {
            resetRevealNodes();
            homeReveal = null;
        });
        homeReveal.play();
    }

    private void resetRevealNodes() {
        if (menuScroll != null) {
            menuScroll.setTranslateX(0);
        }
        if (headerActions != null) {
            headerActions.setTranslateX(0);
            headerActions.setOpacity(1);
            for (Node child : headerActions.getChildren()) {
                child.setTranslateX(0);
                child.setOpacity(1);
            }
        }
        if (homeButton != null) {
            homeButton.setTranslateX(0);
            homeButton.setOpacity(1);
        }
    }

    private void stopHomeReveal() {
        rewinding = false;
        if (homeRewind != null && homeRewind.getStatus() == Animation.Status.RUNNING) {
            homeRewind.stop();
        }
        homeRewind = null;
        if (homeReveal != null && homeReveal.getStatus() == Animation.Status.RUNNING) {
            homeReveal.stop();
        }
        homeReveal = null;
        resetRevealNodes();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        stopHomeReveal();
        if (topBar != null) {
            topBar.onPageHidden();
        }
        stopMotion();
        stopNotice();
        stopDotTimelines();
        for (Skeleton.Shine shine : posterShines) {
            shine.pause();
        }
        if (cards != null) {
            for (StackPane card : cards) {
                card.setCache(false);
            }
        }
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        stopHomeReveal();
        if (topBar != null) {
            topBar.dispose();
        }
        stopMotion();
        stopNotice();
        stopDotTimelines();
        for (Skeleton.Shine shine : posterShines) {
            shine.dispose();
        }
        posterShines.clear();
        if (cards != null) {
            for (StackPane card : cards) {
                card.getChildren().clear();
            }
        }
    }

    private void stopDotTimelines() {
        if (dotActiveTimelines != null) {
            for (int i = 0; i < dotActiveTimelines.length; i++) {
                if (dotActiveTimelines[i] != null) {
                    dotActiveTimelines[i].stop();
                    dotActiveTimelines[i] = null;
                }
            }
        }
        if (dotHoverTimelines != null) {
            for (int i = 0; i < dotHoverTimelines.length; i++) {
                if (dotHoverTimelines[i] != null) {
                    dotHoverTimelines[i].stop();
                    dotHoverTimelines[i] = null;
                }
            }
        }
    }

    private ScrollPane scroll() { return menuScroll; }
    private HBox row() { return cardRow; }

    @FXML void openMovie(MouseEvent event) {
        if (isClick(event)) {
            Navigator.clear("movie");
            Navigator.go("movie");
        }
    }

    @FXML void openSong(MouseEvent event) {
        if (isClick(event)) {
            Navigator.clear("song");
            Navigator.go("song");
        }
    }

    @FXML void openCelebrity(MouseEvent event) {
        if (isClick(event)) {
            Navigator.clear("celebrity");
            Navigator.go("celebrity");
        }
    }

    private boolean isClick(MouseEvent event) {
        return event.getButton() == MouseButton.PRIMARY
                && Math.hypot(event.getSceneX() - pressSceneX,
                event.getSceneY() - pressSceneY) < 8;
    }

    private void setUpCard(StackPane card, int index, String posterName) {
        card.setCursor(Cursor.HAND);
        card.setFocusTraversable(true);

        Rectangle clip = new Rectangle();
        clip.setArcWidth(CARD_RADIUS * 2);
        clip.setArcHeight(CARD_RADIUS * 2);
        clip.widthProperty().bind(card.widthProperty());
        clip.heightProperty().bind(card.heightProperty());
        card.setClip(clip);
        card.setCache(true);
        card.setCacheHint(CacheHint.SPEED);
        addPoster(card, posterName, false);
        addBorder(card);

        card.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                if (index == 0) {
                    Navigator.clear("movie");
                    Navigator.go("movie");
                } else if (index == 1) {
                    Navigator.clear("song");
                    Navigator.go("song");
                } else {
                    Navigator.clear("celebrity");
                    Navigator.go("celebrity");
                }
                event.consume();
            }
        });
        card.focusedProperty().addListener((observable, oldValue, focused) -> {
            // Clicking also focuses the card; only keyboard focus re-centres.
            if (focused && !pressPending && page != index && mode != Mode.DRAG) {
                goTo(index, true);
            }
        });
    }

    private void addPoster(StackPane card, String fileName, boolean locked) {
        URL url = MenuCardsController.class.getResource(POSTER_DIR + fileName);
        if (url == null) {
            System.err.println("[GuessIt] Missing menu poster: " + POSTER_DIR + fileName);
            return;
        }
        Image image = new Image(url.toExternalForm(), 1400, 1400, true, true, true);
        ImageView view = new ImageView(image);
        view.setManaged(false);
        view.setMouseTransparent(true);
        view.setSmooth(true);
        view.setPreserveRatio(false);
        if (locked) {
            // Locked modes: the artwork stays visible but soft-focus. Keep it
            // fully opaque so the card never looks see-through.
            view.setEffect(new GaussianBlur(18));
            view.setScaleX(1.08);
            view.setScaleY(1.08);
            view.setOpacity(1);
        }
        Runnable fit = () -> coverFit(view, image, card.getWidth(), card.getHeight());
        card.widthProperty().addListener((observable, oldWidth, newWidth) -> fit.run());
        card.heightProperty().addListener((observable, oldHeight, newHeight) -> fit.run());
        image.widthProperty().addListener((observable, oldWidth, newWidth) -> fit.run());
        image.heightProperty().addListener((observable, oldHeight, newHeight) -> fit.run());
        posterShines.add(Skeleton.attachImage(card, view, image));
        fit.run();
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

    private static void addBorder(StackPane card) {
        Region border = new Region();
        border.getStyleClass().add("card-border");
        border.setManaged(false);
        border.setMouseTransparent(true);
        Runnable fit = () -> border.resizeRelocate(0, 0, card.getWidth(), card.getHeight());
        card.widthProperty().addListener((observable, oldWidth, newWidth) -> fit.run());
        card.heightProperty().addListener((observable, oldHeight, newHeight) -> fit.run());
        card.getChildren().add(border);
        fit.run();
    }

    // The row is translated by fractional pixels rather than moving the ScrollPane's
    // hvalue, which rounds small movements and makes trackpad motion feel sticky.
    private void applyLayout() {
        double viewportWidth = scroll().getViewportBounds().getWidth();
        if (viewportWidth <= 0) return;

        double oldMax = maxScroll();
        double fraction = oldMax > 0 ? pos / oldMax : 0;
        cardWidth = Math.min(MAX_CARD_WIDTH,
                Math.max(MIN_CARD_WIDTH, viewportWidth - 2 * SIDE_PEEK));
        sideMargin = Math.max(0, (viewportWidth - cardWidth) / 2);

        for (StackPane card : cards) {
            card.setPrefWidth(cardWidth);
            card.setMaxWidth(cardWidth);
        }
        cardRow.setPadding(new Insets(14, sideMargin, 36, sideMargin));

        if (mode == Mode.IDLE) {
            pos = Math.rint(fraction * maxScroll());
            applyPosition();
        }
    }

    private double step() {
        return cardWidth + cardRow.getSpacing();
    }

    private double maxScroll() {
        return Math.max(0, (cards.size() - 1) * step());
    }

    private static double rubber(double over) {
        if (over == 0) return 0;
        double amount = Math.abs(over);
        double shown = OVERSCROLL_DIM
                * (1 - 1 / (amount * EDGE_RESISTANCE / OVERSCROLL_DIM + 1));
        return Math.copySign(shown, over);
    }

    private int nearestPage() {
        return (int) clamp(Math.round(pos / step()), 0, cards.size() - 1);
    }

    private void applyPosition() {
        double max = maxScroll();
        double inside = clamp(pos, 0, max);
        cardRow.setTranslateX(-(inside + rubber(pos - inside)));
        int nearest = nearestPage();
        if (nearest != page) {
            page = nearest;
            updateDots(!rewinding);
        }
    }

    private void goTo(int index, boolean animate) {
        double destination = clamp(index, 0, cards.size() - 1) * step();
        if (!animate || menuScroll.getScene() == null) {
            stopMotion();
            pos = destination;
            applyPosition();
        } else {
            followTo(destination);
        }
    }

    private void followTo(double destination) {
        target = clamp(destination, 0, maxScroll());
        mode = Mode.FOLLOW;
        startLoop();
    }

    private void startLoop() {
        if (loopRunning) return;
        loopRunning = true;
        physicsLastNanos = 0;
        physics.start();
    }

    private void stopMotion() {
        physics.stop();
        loopRunning = false;
        physicsLastNanos = 0;
        mode = Mode.IDLE;
        velocity = 0;
    }

    private void beginDrag(MouseEvent event) {
        stopMotion();
        mode = Mode.DRAG;
        lastDragX = event.getSceneX();
        lastDragNanos = System.nanoTime();
    }

    private void drag(MouseEvent event) {
        long now = System.nanoTime();
        double dt = (now - lastDragNanos) / 1e9;
        lastDragNanos = now;
        double delta = -(event.getSceneX() - lastDragX);
        lastDragX = event.getSceneX();
        pos = clamp(pos + delta, -MAX_OVERPULL, maxScroll() + MAX_OVERPULL);
        if (dt > 0) velocity = 0.65 * velocity + 0.35 * (delta / dt);
        applyPosition();
    }

    private void endDrag() {
        if ((System.nanoTime() - lastDragNanos) / 1e9 > 0.08) velocity = 0;
        velocity = clamp(velocity * FLICK_GAIN, -MAX_FLICK_PX_PER_S, MAX_FLICK_PX_PER_S);
        boolean pulledPastEnd = pos < 0 || pos > maxScroll();
        if (pulledPastEnd) velocity *= 0.25;
        mode = Mode.FLING;
        if (velocity == 0 && !pulledPastEnd) {
            // A slow drag (or a click on a moving row) settles on the nearest
            // card instead of stopping halfway between two.
            followTo(nearestPage() * step());
        } else {
            startLoop();
        }
    }

    private void stepPhysics(double dt) {
        int steps = Math.max(1, (int) Math.ceil(dt * 120));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            if (!integrate(h)) {
                finishMotion();
                return;
            }
        }
        double low = -MAX_OVERPULL;
        double high = maxScroll() + MAX_OVERPULL;
        if (pos < low) { pos = low; if (velocity < 0) velocity = 0; }
        if (pos > high) { pos = high; if (velocity > 0) velocity = 0; }
        applyPosition();
    }

    private boolean integrate(double h) {
        if (mode == Mode.TRACK) {
            pos += (trackTarget - pos) * (1 - Math.exp(-h / TRACK_TAU));
            boolean out = pos < 0 || pos > maxScroll();
            if ((System.nanoTime() - lastTrackNanos) / 1e9 > TRACK_IDLE_S) {
                if (out) {
                    mode = Mode.FLING;
                    velocity = 0;
                    return true;
                }
                return Math.abs(trackTarget - pos) >= 0.3;
            }
            return true;
        }

        if (mode == Mode.FOLLOW) {
            velocity += (FOLLOW_K * (target - pos) - FOLLOW_C * velocity) * h;
            pos += velocity * h;
            return !(Math.abs(target - pos) < 0.3 && Math.abs(velocity) < 20);
        }

        double max = maxScroll();
        if (pos < 0 || pos > max) {
            double end = pos < 0 ? 0 : max;
            velocity += (-BOUNCE_K * (pos - end) - BOUNCE_C * velocity) * h;
            pos += velocity * h;
            return !(Math.abs(pos - end) < 0.4 && Math.abs(velocity) < 25);
        }

        velocity *= Math.exp(-FRICTION * h);
        pos += velocity * h;
        return Math.abs(velocity) >= 10;
    }

    private void finishMotion() {
        pos = mode == Mode.FOLLOW ? target : clamp(pos, 0, maxScroll());
        pos = Math.rint(pos);
        applyPosition();
        stopMotion();
    }

    private void setUpDots() {
        dotActive = new DoubleProperty[dots.length];
        dotHover = new DoubleProperty[dots.length];
        dotActiveTimelines = new Timeline[dots.length];
        dotHoverTimelines = new Timeline[dots.length];
        for (int i = 0; i < dots.length; i++) {
            dotActive[i] = new SimpleDoubleProperty();
            dotHover[i] = new SimpleDoubleProperty();
            final int index = i;
            Region dot = dots[i];
            dot.getStyleClass().setAll("dot");
            dot.setCursor(Cursor.HAND);
            dot.setOnMouseClicked(event -> goTo(index, true));
            dot.setOnMouseEntered(event -> animateDot(dotHover, dotHoverTimelines, index, 1));
            dot.setOnMouseExited(event -> animateDot(dotHover, dotHoverTimelines, index, 0));
            dotActive[i].addListener((observable, oldValue, newValue) -> renderDot(index));
            dotHover[i].addListener((observable, oldValue, newValue) -> renderDot(index));
            renderDot(i);
        }
    }

    private void updateDots(boolean animate) {
        for (int i = 0; i < dots.length; i++) {
            double target = i == page ? 1 : 0;
            if (animate) {
                animateDot(dotActive, dotActiveTimelines, i, target);
            } else {
                dotActive[i].set(target);
            }
        }
    }

    private static void animateDot(DoubleProperty[] properties, Timeline[] timelines,
                                   int index, double target) {
        if (timelines[index] != null) {
            timelines[index].stop();
        }
        Timeline timeline = new Timeline(new KeyFrame(Duration.millis(DOT_MS),
                new KeyValue(properties[index], target, Interpolator.EASE_BOTH)));
        timelines[index] = timeline;
        timeline.play();
    }

    private void renderDot(int index) {
        double active = dotActive[index].get();
        double hover = dotHover[index].get();
        Color idleColor = DOT_IDLE.interpolate(DOT_HOVER, hover);
        Color color = idleColor.interpolate(DOT_ACTIVE, active);
        double width = DOT_IDLE_W + (DOT_ACTIVE_W - DOT_IDLE_W) * active;
        double idleOpacity = 0.55 + 0.45 * hover;

        Region dot = dots[index];
        dot.setBackground(new Background(new BackgroundFill(
                color, new CornerRadii(99), Insets.EMPTY)));
        dot.setMinWidth(width);
        dot.setPrefWidth(width);
        dot.setMaxWidth(width);
        dot.setOpacity(idleOpacity + (1 - idleOpacity) * active);
    }

    private static double clamp(double value, double low, double high) {
        return value < low ? low : Math.min(value, high);
    }

    /* ======================================================= locked modes */

    /** Locked card feedback: a big centered "Coming soon" over the dimmed card. */
    private void announceLocked(StackPane card) {
        Node notice = findByStyle(card, "lock-notice");
        if (!(notice instanceof Label label)) {
            return;
        }
        Node box = findByStyle(card, "lock-box");

        stopNotice();

        label.setVisible(true);
        label.setOpacity(0);
        label.setScaleX(0.92);
        label.setScaleY(0.92);

        noticeTimeline = new Timeline(
                new KeyFrame(Duration.ZERO,
                        new KeyValue(label.opacityProperty(), 0),
                        new KeyValue(label.scaleXProperty(), 0.92),
                        new KeyValue(label.scaleYProperty(), 0.92)),
                new KeyFrame(Duration.millis(240),
                        new KeyValue(label.opacityProperty(), 1, Interpolator.EASE_OUT),
                        new KeyValue(label.scaleXProperty(), 1, Interpolator.EASE_OUT),
                        new KeyValue(label.scaleYProperty(), 1, Interpolator.EASE_OUT)));

        if (box != null) {
            noticeTimeline.getKeyFrames().addAll(
                    new KeyFrame(Duration.millis(280),
                            new KeyValue(box.opacityProperty(), 0, Interpolator.EASE_OUT)),
                    new KeyFrame(Duration.millis(1750),
                            new KeyValue(box.opacityProperty(), 0)),
                    new KeyFrame(Duration.millis(2050),
                            new KeyValue(box.opacityProperty(), 1, Interpolator.EASE_IN)));
        }

        noticeTimeline.getKeyFrames().addAll(
                new KeyFrame(Duration.millis(1750),
                        new KeyValue(label.opacityProperty(), 1)),
                new KeyFrame(Duration.millis(2050),
                        new KeyValue(label.opacityProperty(), 0, Interpolator.EASE_IN)));

        noticeTimeline.setOnFinished(event -> clearNotice(label, box));
        activeNotice = label;
        activeBox = box;
        noticeTimeline.play();
    }

    private void stopNotice() {
        if (noticeTimeline != null) {
            noticeTimeline.stop();
            noticeTimeline = null;
        }
        if (activeNotice != null) {
            activeNotice.setVisible(false);
            activeNotice.setOpacity(0);
            activeNotice = null;
        }
        if (activeBox != null) {
            activeBox.setOpacity(1);
            activeBox = null;
        }
    }

    private void clearNotice(Label label, Node box) {
        if (label != null) {
            label.setVisible(false);
            label.setOpacity(0);
            label.setScaleX(1);
            label.setScaleY(1);
        }
        if (box != null) {
            box.setOpacity(1);
        }
        if (label == activeNotice) {
            activeNotice = null;
            activeBox = null;
            noticeTimeline = null;
        }
    }

    private static Node findByStyle(Parent parent, String styleClass) {
        for (Node child : parent.getChildrenUnmodifiable()) {
            if (child.getStyleClass().contains(styleClass)) {
                return child;
            }
            if (child instanceof Parent nested) {
                Node found = findByStyle(nested, styleClass);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
