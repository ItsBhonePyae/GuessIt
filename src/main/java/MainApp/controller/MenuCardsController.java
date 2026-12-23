package MainApp.controller;

import MainApp.util.AuthLogout;
import MainApp.util.Branding;
import MainApp.util.Icons;
import MainApp.util.Navigator;
import MainApp.util.Skeleton;
import MainApp.util.PageLifecycle;
import MainApp.util.Session;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.value.ChangeListener;
import javafx.fxml.FXML;
import javafx.scene.Scene;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.CacheHint;
import javafx.scene.Cursor;
import javafx.scene.Group;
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
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Elastic three-card carousel, ported from Controller/MenuApp.java. */
public class MenuCardsController implements PageLifecycle {

    @FXML private BorderPane menuRoot;
    @FXML private ImageView brandLogo;
    @FXML private Button mainMenuButton;
    @FXML private Button logoutButton;
    @FXML private ScrollPane menuScroll;
    @FXML private HBox cardRow;
    @FXML private StackPane movieCard;
    @FXML private StackPane songCard;
    @FXML private StackPane celebrityCard;
    @FXML private Pane topPosterBand;
    @FXML private Pane bottomPosterBand;
    @FXML private Region dot1;
    @FXML private Region dot2;
    @FXML private Region dot3;

    private Timeline noticeTimeline;
    private Label activeNotice;
    private Node activeBox;
    private boolean pageVisible = true;
    private boolean disposed;
    private record MarqueeDrift(Pane band, HBox row, AnimationTimer drift,
                                ChangeListener<Scene> sceneListener) {
    }
    private final List<MarqueeDrift> marqueeDrifts = new ArrayList<>();
    private final List<Skeleton.Shine> posterShines = new ArrayList<>();

    private static final double CARD_RADIUS = 18;
    private static final double MAX_CARD_WIDTH = 1000;
    private static final double MIN_CARD_WIDTH = 520;
    private static final double SIDE_PEEK = 120;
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
    private static final Color DOT_IDLE_LIGHT = Color.web("#9a9a9a");
    private static final Color DOT_HOVER_LIGHT = Color.web("#6b6b6b");
    private static final Color DOT_ACTIVE_LIGHT = Color.web("#111111");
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
        Branding.install(brandLogo);
        setUpMarquees();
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

        setUpCard(movieCard, 0, "view-3d-cinema-theatre-room.jpg");
        setUpCard(songCard, 1,
                "beautiful-shot-live-concert-performance-with-yellow-light-show-big-crowd-cheering.jpg");
        setUpCard(celebrityCard, 2, "red-carpet-luxury-hotel.jpg");

        dots[0] = dot1; dots[1] = dot2; dots[2] = dot3;
        setUpDots();
        bindThemeWatcher();
        page = 0;
        updateDots(false);
        if (logoutButton != null) {
            logoutButton.setVisible(Session.signedIn());
        }
        Icons.on(mainMenuButton, Feather.HOME, 14);
        Icons.on(logoutButton, Feather.LOG_OUT, 14);
    }

    @Override
    public void onPageShown() {
        if (disposed) {
            return;
        }
        pageVisible = true;
        if (cards != null) {
            for (StackPane card : cards) {
                card.setCache(true);
                card.setCacheHint(CacheHint.SPEED);
            }
        }
        if (marqueeDrifts.isEmpty()) {
            setUpMarquees();
        }
        bindThemeWatcher();
        applyLayout();
        if (dotActive != null) {
            updateDots(false);
        }
        renderAllDots();
    }

    @Override
    public void onPageHidden() {
        if (disposed) {
            return;
        }
        pageVisible = false;
        stopMotion();
        stopNotice();
        stopDotTimelines();
        clearMarquees();
        for (Skeleton.Shine shine : posterShines) {
            shine.dispose();
        }
        posterShines.clear();
        if (cards != null) {
            for (StackPane card : cards) {
                card.setCache(false);
            }
        }
        unbindThemeWatcher();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        stopMotion();
        stopNotice();
        stopDotTimelines();
        clearMarquees();
        unbindThemeWatcher();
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

    private void clearMarquees() {
        for (MarqueeDrift entry : marqueeDrifts) {
            entry.drift().stop();
            entry.row().sceneProperty().removeListener(entry.sceneListener());
            entry.band().getChildren().clear();
        }
        marqueeDrifts.clear();
        if (topPosterBand != null) {
            topPosterBand.getChildren().clear();
        }
        if (bottomPosterBand != null) {
            bottomPosterBand.getChildren().clear();
        }
    }

    private ScrollPane scroll() { return menuScroll; }
    private HBox row() { return cardRow; }

    /**
     * Two slow poster rows behind the menu: movie posters drift left to right
     * along the top, song posters right to left along the bottom.
     */
    private void setUpMarquees() {
        List<String> movies = posterUrls("/assets/TMDB movie posters/movies/");
        List<String> songs = posterUrls("/assets/TMDB movie posters/songs/");

        setUpMarquee(topPosterBand, movies, 132, true);
        setUpMarquee(bottomPosterBand, songs, 150, false);
    }

    private void setUpMarquee(Pane band, List<String> urls, double height, boolean toRight) {
        if (band == null || urls.isEmpty()) {
            return;
        }
        HBox row = new HBox(16);
        row.setManaged(false);
        row.setLayoutY(6);
        row.setMouseTransparent(true);
        band.getChildren().add(row);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(band.widthProperty());
        clip.heightProperty().bind(band.heightProperty());
        band.setClip(clip);

        List<String> trimmed = urls.size() > 18 ? urls.subList(0, 18) : urls;
        // Two copies make the loop seamless. Load synchronously so the row's
        // width (and one drift cycle) is known before the rows start moving.
        for (int pass = 0; pass < 2; pass++) {
            for (String url : trimmed) {
                Image image = new Image(url, height * 2, height * 2, true, true, false);
                // Blur once into a bitmap: a live GaussianBlur on a moving node
                // re-renders every frame and makes the drift shimmer/shake.
                ImageView view = new ImageView(soften(image, 5.0));
                view.setFitHeight(height);
                view.setPreserveRatio(true);
                view.setSmooth(true);
                view.setCache(true);
                view.setCacheHint(CacheHint.QUALITY);
                row.getChildren().add(view);
            }
        }
        row.setMinWidth(Region.USE_PREF_SIZE);
        row.setMaxWidth(Region.USE_PREF_SIZE);
        double cycle = (row.prefWidth(-1) + row.getSpacing()) / 2;
        if (cycle <= 0) {
            return;
        }

        // Drive the drift from elapsed time, not a restarting transition, so
        // the wrap-around is invisible and frames never jump or jitter.
        double speed = 12; // px per second
        double[] offset = {0};
        long[] last = {0};
        AnimationTimer drift = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (last[0] == 0) {
                    last[0] = now;
                    return;
                }
                double dt = Math.min(0.05, (now - last[0]) / 1e9);
                last[0] = now;
                offset[0] = (offset[0] + dt * speed) % cycle;
                row.setTranslateX(toRight ? -cycle + offset[0] : -offset[0]);
            }
        };
        ChangeListener<Scene> sceneListener = (o, before, scene) -> {
            last[0] = 0;
            if (scene == null || !pageVisible || disposed) {
                drift.stop();
            } else {
                drift.start();
            }
        };
        row.sceneProperty().addListener(sceneListener);
        marqueeDrifts.add(new MarqueeDrift(band, row, drift, sceneListener));
        if (row.getScene() != null && pageVisible && !disposed) {
            drift.start();
        }
    }

    /** Bakes a Gaussian blur into an image once, off the animation path. */
    private static Image soften(Image image, double radius) {
        ImageView view = new ImageView(image);
        view.setEffect(new GaussianBlur(radius));
        Group group = new Group(view);
        // A snapshot needs the node to resolve CSS/layout; an offscreen scene
        // is enough and never gets shown.
        new javafx.scene.Scene(group);
        javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
        params.setFill(Color.TRANSPARENT);
        return group.snapshot(params, null);
    }

    /** Pictures in one resource folder, as loadable URLs. */
    private static List<String> posterUrls(String resourceDir) {
        List<String> urls = new ArrayList<>();
        URL directory = MenuCardsController.class.getResource(resourceDir);
        if (directory == null || !"file".equalsIgnoreCase(directory.getProtocol())) {
            return urls;
        }
        try (Stream<Path> files = Files.list(Path.of(directory.toURI()))) {
            files.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.toLowerCase(java.util.Locale.ROOT)
                            .matches(".*\\.(png|jpe?g)$"))
                    .sorted()
                    .forEach(name -> {
                        URL url = MenuCardsController.class.getResource(resourceDir + name);
                        if (url != null) {
                            urls.add(url.toExternalForm());
                        }
                    });
        } catch (Exception ignored) {
            // A jar has no directory to list; the rows stay empty then.
        }
        return urls;
    }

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
            announceLocked(celebrityCard);
        }
    }

    @FXML void handleMainMenu() {
        Navigator.go("menu");
    }

    @FXML void handleLogout() {
        AuthLogout.run();
        Navigator.clear("menu");
        Navigator.clear("movie");
        Navigator.clear("song");
        Navigator.go("login");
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
        addPoster(card, posterName, index == 2);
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
                    announceLocked(celebrityCard);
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
            updateDots(true);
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

    private Parent watchedThemeRoot;
    private Scene watchedScene;
    private ChangeListener<Scene> themeSceneListener;
    private ChangeListener<Parent> themeRootListener;
    private final javafx.beans.value.ChangeListener<String> themeStyleListener =
            (o, oldStyle, newStyle) -> renderAllDots();
    private final javafx.collections.ListChangeListener<String> themeClassListener =
            change -> renderAllDots();

    /**
     * Repaints the dots whenever the active palette changes (Settings live
     * preview / save). Navigator applies the tokens and theme class to the
     * scene root wrapper, not to the cached page root.
     */
    private void bindThemeWatcher() {
        if (menuRoot == null || themeSceneListener != null) {
            return;
        }
        themeSceneListener = (o, oldScene, scene) -> {
            detachThemeRootListener();
            if (scene != null) {
                themeRootListener = (obs, oldRoot, newRoot) -> watchThemeRoot(newRoot);
                scene.rootProperty().addListener(themeRootListener);
                watchedScene = scene;
            }
            watchThemeRoot(scene == null ? null : scene.getRoot());
        };
        menuRoot.sceneProperty().addListener(themeSceneListener);
        Scene scene = menuRoot.getScene();
        if (scene != null) {
            themeRootListener = (obs, oldRoot, newRoot) -> watchThemeRoot(newRoot);
            scene.rootProperty().addListener(themeRootListener);
            watchedScene = scene;
            watchThemeRoot(scene.getRoot());
        } else {
            watchThemeRoot(null);
        }
    }

    private void detachThemeRootListener() {
        if (watchedScene != null && themeRootListener != null) {
            watchedScene.rootProperty().removeListener(themeRootListener);
        }
        themeRootListener = null;
        watchedScene = null;
    }

    private void unbindThemeWatcher() {
        if (menuRoot != null && themeSceneListener != null) {
            menuRoot.sceneProperty().removeListener(themeSceneListener);
        }
        themeSceneListener = null;
        detachThemeRootListener();
        watchThemeRoot(null);
    }

    private void watchThemeRoot(Parent root) {
        if (watchedThemeRoot != null) {
            watchedThemeRoot.styleProperty().removeListener(themeStyleListener);
            watchedThemeRoot.getStyleClass().removeListener(themeClassListener);
        }
        watchedThemeRoot = root;
        if (root != null) {
            root.styleProperty().addListener(themeStyleListener);
            root.getStyleClass().addListener(themeClassListener);
        }
        renderAllDots();
    }

    private boolean isLightTheme() {
        for (Node node = menuRoot; node != null; node = node.getParent()) {
            if (node.getStyleClass().contains("player-light")) {
                return true;
            }
            if (node.getStyleClass().contains("player-dark")) {
                return false;
            }
        }
        return false;
    }

    private void renderAllDots() {
        if (dotActive == null) {
            return;
        }
        for (int i = 0; i < dots.length; i++) {
            renderDot(i);
        }
    }

    private void renderDot(int index) {
        boolean light = isLightTheme();
        Color idle = light ? DOT_IDLE_LIGHT : DOT_IDLE;
        Color hoverCol = light ? DOT_HOVER_LIGHT : DOT_HOVER;
        Color activeCol = light ? DOT_ACTIVE_LIGHT : DOT_ACTIVE;
        double active = dotActive[index].get();
        double hover = dotHover[index].get();
        Color idleColor = idle.interpolate(hoverCol, hover);
        Color color = idleColor.interpolate(activeCol, active);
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
