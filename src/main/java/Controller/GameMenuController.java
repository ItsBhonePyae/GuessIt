package Controller;

import com.guessit.actualapp.db.Database;
import com.guessit.actualapp.db.RememberMe;
import com.guessit.actualapp.test_controller.AuthState;
import javafx.animation.*;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.CacheHint;
import javafx.scene.Cursor;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.net.URL;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.List;


import com.guessit.actualapp.db.Database;
import com.guessit.actualapp.db.RememberMe;
import com.guessit.actualapp.test_controller.AuthState;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.scene.CacheHint;
import javafx.scene.Cursor;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.net.URL;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Game menu (View/Menu.fxml).
 *
 * <p>The three game cards sit in a horizontal row that scrolls freely: drag it
 * and let go for momentum, use the mouse wheel / trackpad, the Left / Right
 * arrow keys, Tab focus, or the pagination dots. Nothing snaps. All movement
 * goes through one small physics loop so it stays continuous and smooth, with a
 * soft rubber-band at both ends. Every card opens an information dialog for
 * now — the mode screens are not wired up yet.</p>
 *
 * <p>Logout updates the UI immediately and revokes the session on a
 * background thread, so a slow database never freezes the window.</p>
 */
public class GameMenuController {

    private static final String GUEST_NAME = "Guest Player";
    private static final double CARD_RADIUS = 18;
    private static final double CLICK_TOLERANCE_PX = 8;
    private static final double MAX_CARD_WIDTH = 1000;
    private static final double MIN_CARD_WIDTH = 520;
    private static final double SIDE_PEEK_PX = 120;
    // Posters are decoded at most this many px on the longest side (card is 1000 px wide).
    private static final double POSTER_MAX_PX = 1400;
    // src/main/resources/assets/card posters/  ->  classpath /assets/card posters/
    private static final String POSTER_DIR = "/assets/card posters/";

    // ---- scroll feel (tweak these) ----
    private static final double WHEEL_PX_PER_NOTCH = 230;   // mouse wheel distance per notch
    private static final double TRACKPAD_GAIN = 1.6;        // trackpad / touch sensitivity
    private static final double FLICK_GAIN = 1.3;           // share of release speed kept after a drag
    private static final double MAX_FLICK_PX_PER_S = 9000;
    private static final double FRICTION = 3.0;             // higher = glide stops sooner
    private static final double EDGE_RESISTANCE = 0.55;     // how quickly the rubber band tightens (higher = stiffer)
    private static final double OVERSCROLL_DIM = 200;       // max px the row can ever be pulled past an end on screen
    private static final double MAX_OVERPULL = 700;         // raw pull limit past an end (keeps the spring-back short)
    private static final double WHEEL_KICK_GAIN = 8;        // wheel notch into an end -> outward push (px/s per px)
    private static final double WHEEL_KICK_MAX = 2600;

    // ---- pagination dots ----
    private static final double DOT_MS = 260;
    private static final double DOT_IDLE_W = 6, DOT_ACTIVE_W = 26;
    private static final Color DOT_IDLE = Color.web("#6b6b6b");
    private static final Color DOT_HOVER = Color.web("#9a9a9a");
    private static final Color DOT_ACTIVE = Color.web("#c6a15b");
    private static final double TRACK_TAU = 0.03;          // trackpad smoothing (s): lower = more direct, higher = silkier
    private static final double TRACK_IDLE_S = 0.07;        // no trackpad input for this long = fingers lifted
    private static final double BOUNCE_K = 420;             // spring back from the ends
    private static final double BOUNCE_C = 40;
    private static final double FOLLOW_K = 700;             // smooth glide to a target (wheel, dots, arrows)
    private static final double FOLLOW_C = 53;              // ~ 2 * sqrt(K): critically damped, no wobble

    private enum Mode { IDLE, DRAG, FLING, FOLLOW, TRACK }

    @FXML
    private BorderPane menuRoot;
    @FXML private VBox menuIntro;
    @FXML private Label welcomeLabel;
    @FXML private Button logoutButton;
    @FXML private ScrollPane menuScroll;
    @FXML private HBox cardRow;
    @FXML private StackPane movieCard, songCard, celebrityCard;
    @FXML private Region dot1, dot2, dot3;

    private List<StackPane> cards;
    private List<Region> dots;
    private DoubleProperty[] dotActive;   // 0 = idle dot, 1 = active pill (animated)
    private DoubleProperty[] dotHover;
    private Timeline[] dotActiveTl, dotHoverTl;

    /** Index of the card nearest to the current scroll position (drives the dots). */
    private int page = 0;

    // Motion state. The row is moved with a sub-pixel translateX (never through the
    // ScrollPane's hvalue, which rounds to whole pixels and makes slow motion stutter).
    private AnimationTimer physics;
    private long physicsLastNanos;
    private Mode mode = Mode.IDLE;
    private double pos;        // scroll offset in px; may leave 0..maxScroll while rubber-banding
    private double velocity;   // px / s
    private double target;     // FOLLOW target
    private double lastDragX;
    private long lastDragNanos;
    private double trackTarget;   // TRACK: where the trackpad input says the row should be
    private long lastTrackNanos;
    private boolean loopRunning;

    // current responsive layout
    private double cardWidth = MAX_CARD_WIDTH;
    private double sideMargin = 140;

    // press tracking
    private double pressSceneX = Double.NaN;
    private double pressSceneY = Double.NaN;

    // ------------------------------------------------------------------ setup
    int sessionId;
    String email=LoginController.email;
    @FXML
    private void initialize() {
        cards = List.of(movieCard, songCard, celebrityCard);
        dots = List.of(dot1, dot2, dot3);

        setUpCard(movieCard, 0, this::showMovie);
        setUpCard(songCard, 1, this::showSong);
        setUpCard(celebrityCard, 2, this::showCelebrity);
        addPoster(movieCard, "view-3d-cinema-theatre-room.jpg");
        addPoster(songCard, "beautiful-shot-live-concert-performance-with-yellow-light-show-big-crowd-cheering.jpg");
        addPoster(celebrityCard, "red-carpet-luxury-hotel.jpg");
        for (StackPane card : cards) addBorder(card);   // last, so it sits above poster and fade
        setUpDots();
        menuScroll.setPannable(false);   // dragging is handled below, with momentum
        setUpCarousel();

        logoutButton.setCursor(Cursor.HAND);
//        refreshHeader();
        updateDots(false);
    }

    private void setUpCard(StackPane card, int index, Runnable action) {
        card.setCursor(Cursor.HAND);
        card.setFocusTraversable(true);

        // JavaFX does not round a CSS background-image, so clip the whole card
        // to a rounded rectangle (arc size = 2 x radius). Matches the CSS radius.
        Rectangle clip = new Rectangle();
        clip.setArcWidth(CARD_RADIUS * 2);
        clip.setArcHeight(CARD_RADIUS * 2);
        clip.widthProperty().bind(card.widthProperty());
        clip.heightProperty().bind(card.heightProperty());
        card.setClip(clip);

        // Each card (rounded clip + photo + gradient) is drawn once into a bitmap, so sliding the
        // row is a cheap move. Cached per card, not per row: a bitmap as wide as the whole row can
        // exceed the GPU's maximum texture size, and then JavaFX silently skips the cache.
        card.setCache(true);
        card.setCacheHint(CacheHint.SPEED);

        // Remember where the press happened so a drag is not mistaken for a click.
        card.addEventHandler(MouseEvent.MOUSE_PRESSED, e -> {
            pressSceneX = e.getSceneX();
            pressSceneY = e.getSceneY();
        });

        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) {
                action.run();
                e.consume();
            }
        });

        // Tabbing onto a card brings it into view.
        card.focusedProperty().addListener((obs, was, focused) -> {
            if (focused && page != index) goTo(index, true);
        });
    }

    // ----------------------------------------------------------------- posters

    /**
     * Loads a card photo from the classpath, downscaled, and draws it behind the card
     * content ("cover" fit). Decoded at a sensible size and in the background instead of
     * at full resolution.
     */
    private void addPoster(StackPane card, String fileName) {
        Image image = loadPoster(fileName);
        if (image == null) return;   // the card simply keeps its solid colour

        ImageView view = new ImageView(image);
        view.setManaged(false);          // never affects the card's size
        view.setMouseTransparent(true);
        view.setSmooth(true);
        view.setPreserveRatio(false);    // the viewport already has the card's aspect ratio

        Runnable fit = () -> coverFit(view, image, card.getWidth(), card.getHeight());
        card.widthProperty().addListener((obs, o, n) -> fit.run());
        card.heightProperty().addListener((obs, o, n) -> fit.run());
        image.widthProperty().addListener((obs, o, n) -> fit.run());    // fires when background loading ends
        image.heightProperty().addListener((obs, o, n) -> fit.run());

        card.getChildren().add(0, view);  // behind the fade and the text
        fit.run();
    }

    /**
     * Draws the card edge as a top layer. A CSS border on the card itself is painted under its
     * children, so the poster and the fade covered it and only slivers showed at the corners.
     */
    private void addBorder(StackPane card) {
        Region border = new Region();
        border.getStyleClass().add("card-border");
        border.setManaged(false);
        border.setMouseTransparent(true);
        Runnable fit = () -> border.resizeRelocate(0, 0, card.getWidth(), card.getHeight());
        card.widthProperty().addListener((obs, o, n) -> fit.run());
        card.heightProperty().addListener((obs, o, n) -> fit.run());
        card.getChildren().add(border);
        fit.run();
    }

    private Image loadPoster(String fileName) {
        URL url = MenuController.class.getResource(POSTER_DIR + fileName);
        if (url == null) {
            System.err.println("[menu] poster not found on classpath: " + POSTER_DIR + fileName
                    + "  (is it under src/main/resources? try Build > Rebuild Project)");
            return null;   // the card simply keeps its solid colour
        }
        // bounding box + keep ratio + smooth + load in background
        return new Image(url.toExternalForm(), POSTER_MAX_PX, POSTER_MAX_PX, true, true, true);
    }

    private static void coverFit(ImageView view, Image image, double w, double h) {
        double iw = image.getWidth(), ih = image.getHeight();
        if (iw <= 0 || ih <= 0 || w <= 0 || h <= 0) return;
        double scale = Math.max(w / iw, h / ih);
        double vw = w / scale, vh = h / scale;
        view.setViewport(new Rectangle2D((iw - vw) / 2, (ih - vh) / 2, vw, vh));
        view.setFitWidth(w);
        view.setFitHeight(h);
    }

    private void setUpDots() {
        int n = dots.size();
        dotActive = new DoubleProperty[n];
        dotHover = new DoubleProperty[n];
        dotActiveTl = new Timeline[n];
        dotHoverTl = new Timeline[n];
        for (int i = 0; i < n; i++) {
            dotActive[i] = new SimpleDoubleProperty(0);
            dotHover[i] = new SimpleDoubleProperty(0);
        }
        for (int i = 0; i < dots.size(); i++) {
            final int target = i;
            Region dot = dots.get(i);
            dot.setCursor(Cursor.HAND);
            dot.setOnMouseClicked(e -> goTo(target, true));
            // Width, colour and opacity are driven from code (not CSS classes) so they can animate.
            dot.getStyleClass().setAll("dot");
            final int ix = i;
            dotActive[i].addListener((o, a, b) -> renderDot(ix));
            dotHover[i].addListener((o, a, b) -> renderDot(ix));
            dot.setOnMouseEntered(e -> animateDot(dotHover, dotHoverTl, ix, 1));
            dot.setOnMouseExited(e -> animateDot(dotHover, dotHoverTl, ix, 0));
            renderDot(i);
        }
    }

    private void setUpCarousel() {
        physics = new AnimationTimer() {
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

        // Window resized: re-centre the cards and keep the same relative position.
        menuScroll.viewportBoundsProperty().addListener((obs, oldB, newB) -> applyLayout());

        // ---- mouse drag with momentum ----
        menuScroll.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            pressSceneX = e.getSceneX();
            pressSceneY = e.getSceneY();
            if (e.getButton() == MouseButton.PRIMARY) beginDrag(e);
        });
        menuScroll.addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (mode == Mode.DRAG) drag(e);
        });
        menuScroll.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            if (mode == Mode.DRAG) endDrag();
        });

        // ---- wheel / trackpad ----
        menuScroll.addEventFilter(ScrollEvent.SCROLL, e -> {
            e.consume();
            double max = maxScroll();
            if (max <= 0) return;

            double delta = Math.abs(e.getDeltaX()) > Math.abs(e.getDeltaY())
                    ? e.getDeltaX() : e.getDeltaY();
            if (delta == 0) return;

            // Real mouse-wheel notches report text units (lines/pages) or exact multiples of 40.
            // Touchpad swipes do not, even when a fast swipe produces a large delta.
            boolean textUnits = e.getTextDeltaYUnits() != ScrollEvent.VerticalTextScrollUnits.NONE
                    || e.getTextDeltaXUnits() != ScrollEvent.HorizontalTextScrollUnits.NONE;
            boolean wheelNotch = !e.isInertia() && e.getTouchCount() == 0
                    && (textUnits || (Math.abs(delta) >= 40 && delta % 40 == 0));
            if (wheelNotch) {
                // Mouse wheel: glide toward an accumulating target; quick notches blend with no jerk.
                double base = (mode == Mode.FOLLOW) ? target : pos;
                double want = base - (delta / 40.0) * WHEEL_PX_PER_NOTCH;
                followTo(want);              // target is clamped to the ends
                double excess = want - target;
                if (excess != 0) {
                    // Scrolled into an end: push the row past it so it stretches and springs back.
                    double kick = Math.signum(excess) * Math.min(Math.abs(excess) * WHEEL_KICK_GAIN, WHEEL_KICK_MAX);
                    velocity = clamp(velocity + kick, -3200, 3200);
                }
            } else {
                // Trackpad / touch: already smooth hardware input, follow it directly.
                // It may stretch past the ends; the rubber band releases once input pauses.
                // Input arrives in uneven bursts, so the loop eases toward it each frame
                // instead of jumping on every event.
                double base = (mode == Mode.TRACK) ? trackTarget : pos;
                if (mode != Mode.TRACK) {
                    velocity = 0;
                    mode = Mode.TRACK;
                }
                trackTarget = clamp(base - delta * TRACKPAD_GAIN, -MAX_OVERPULL, max + MAX_OVERPULL);
                lastTrackNanos = System.nanoTime();
                startLoop();
            }
        });

        // ---- arrow keys ----
        menuScroll.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.RIGHT) {
                goTo(page + 1, true);
                e.consume();
            } else if (e.getCode() == KeyCode.LEFT) {
                goTo(page - 1, true);
                e.consume();
            }
        });
    }

    // ----------------------------------------------------------------- layout

    /** Sizes the cards to the window and centres them, with a peek of the neighbours. */
    private void applyLayout() {
        double viewportWidth = menuScroll.getViewportBounds().getWidth();
        if (viewportWidth <= 0) return;

        double oldMax = maxScroll();
        double fraction = oldMax > 0 ? pos / oldMax : 0;

        cardWidth = Math.min(MAX_CARD_WIDTH, Math.max(MIN_CARD_WIDTH, viewportWidth - 2 * SIDE_PEEK_PX));
        sideMargin = Math.max(0, (viewportWidth - cardWidth) / 2);

        for (StackPane card : cards) {
            card.setPrefWidth(cardWidth);
            card.setMaxWidth(cardWidth);
        }
        cardRow.setPadding(new Insets(14, sideMargin, 36, sideMargin));
        menuIntro.setPadding(new Insets(24, sideMargin, 6, sideMargin));

        if (mode == Mode.IDLE) {
            pos = Math.rint(fraction * maxScroll());
            applyPosition();
        }
    }

    // ----------------------------------------------------------------- motion

    private double step() {
        return cardWidth + cardRow.getSpacing();
    }

    /** Scroll range in px: with centred cards, the first and last card sit exactly at the ends. */
    private double maxScroll() {
        return Math.max(0, (cards.size() - 1) * step());
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.min(hi, Math.max(lo, v));
    }

    /** Maps raw pull distance past an end to the (smaller) distance shown on screen. */
    private static double rubber(double over) {
        if (over == 0) return 0;
        double a = Math.abs(over);
        double shown = OVERSCROLL_DIM * (1 - 1 / (a * EDGE_RESISTANCE / OVERSCROLL_DIM + 1));
        return Math.copySign(shown, over);
    }

    private int nearestPage() {
        return (int) clamp(Math.round(pos / step()), 0, cards.size() - 1);
    }

    /** Puts the row at {@code pos} (sub-pixel) and keeps the dots in sync. */
    private void applyPosition() {
        double max = maxScroll();
        double inside = clamp(pos, 0, max);
        // Past an end the on-screen stretch is compressed: the further out, the harder it resists.
        cardRow.setTranslateX(-(inside + rubber(pos - inside)));
        int nearest = nearestPage();
        if (nearest != page) {
            page = nearest;
            updateDots(true);
        }
    }

    /** Scrolls so that card {@code index} is centred (dots, arrow keys, Tab focus). */
    private void goTo(int index, boolean animate) {
        double t = clamp(index, 0, cards.size() - 1) * step();
        if (!animate || menuScroll.getScene() == null) {
            stopMotion();
            pos = t;
            applyPosition();
        } else {
            followTo(t);
        }
    }

    private void followTo(double t) {
        target = clamp(t, 0, maxScroll());
        mode = Mode.FOLLOW;          // keeps current velocity, so retargeting is seamless
        startLoop();
    }

    private void startLoop() {
        if (loopRunning) return;   // restarting a running timer would drop a frame every call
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

    private void beginDrag(MouseEvent e) {
        stopMotion();                // catches the row instantly, even mid-glide or mid-bounce
        mode = Mode.DRAG;
        lastDragX = e.getSceneX();
        lastDragNanos = System.nanoTime();
    }

    private void drag(MouseEvent e) {
        long now = System.nanoTime();
        double dt = (now - lastDragNanos) / 1e9;
        lastDragNanos = now;

        double delta = -(e.getSceneX() - lastDragX);
        lastDragX = e.getSceneX();

        // Raw movement follows the finger 1:1; applyPosition() compresses whatever is past an end.
        double max = maxScroll();
        pos = clamp(pos + delta, -MAX_OVERPULL, max + MAX_OVERPULL);
        if (dt > 0) velocity = 0.65 * velocity + 0.35 * (delta / dt);   // smoothed release speed
        applyPosition();
    }

    private void endDrag() {
        if ((System.nanoTime() - lastDragNanos) / 1e9 > 0.08) velocity = 0;   // held still before letting go
        velocity = clamp(velocity * FLICK_GAIN, -MAX_FLICK_PX_PER_S, MAX_FLICK_PX_PER_S);
        boolean pulledPastEnd = pos < 0 || pos > maxScroll();
        if (pulledPastEnd) velocity *= 0.25;   // let go while stretched: just ease back, don't throw it further
        mode = Mode.FLING;

        if (velocity == 0 && !pulledPastEnd) {
            finishMotion();
        } else {
            startLoop();
        }
    }

    private void stepPhysics(double dt) {
        // small fixed sub-steps keep the springs stable and the motion even
        int steps = Math.max(1, (int) Math.ceil(dt * 120));
        double h = dt / steps;
        for (int i = 0; i < steps; i++) {
            if (!integrate(h)) {
                finishMotion();
                return;
            }
        }
        // never let a hard fling stretch the row absurdly far past an end
        double lo = -MAX_OVERPULL, hi = maxScroll() + MAX_OVERPULL;
        if (pos < lo) { pos = lo; if (velocity < 0) velocity = 0; }
        if (pos > hi) { pos = hi; if (velocity > 0) velocity = 0; }
        applyPosition();
    }

    /** One physics step. Returns false once the motion has settled. */
    private boolean integrate(double h) {
        if (mode == Mode.TRACK) {
            pos += (trackTarget - pos) * (1 - Math.exp(-h / TRACK_TAU));
            double max = maxScroll();
            boolean out = pos < 0 || pos > max;
            if ((System.nanoTime() - lastTrackNanos) / 1e9 > TRACK_IDLE_S) {
                if (out) {                       // fingers lifted while stretched: spring back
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
            // past an end: spring back softly
            double end = pos < 0 ? 0 : max;
            velocity += (-BOUNCE_K * (pos - end) - BOUNCE_C * velocity) * h;
            pos += velocity * h;
            return !(Math.abs(pos - end) < 0.4 && Math.abs(velocity) < 25);
        }

        // free glide: speed fades out exponentially, like a phone
        velocity *= Math.exp(-FRICTION * h);
        pos += velocity * h;
        return Math.abs(velocity) >= 10;
    }

    private void finishMotion() {
        pos = (mode == Mode.FOLLOW) ? target : clamp(pos, 0, maxScroll());
        pos = Math.rint(pos);        // whole pixel at rest keeps text crisp
        applyPosition();
        stopMotion();
    }

    /** Moves the active pill to the current page. {@code animate = false} jumps (first layout). */
    private void updateDots(boolean animate) {
        for (int i = 0; i < dots.size(); i++) {
            double to = i == page ? 1 : 0;
            if (animate) {
                animateDot(dotActive, dotActiveTl, i, to);
            } else {
                dotActive[i].set(to);
            }
        }
    }

    private void animateDot(DoubleProperty[] props, Timeline[] timelines, int i, double to) {
        if (timelines[i] != null) timelines[i].stop();   // retargets smoothly from the current value
        Timeline t = new Timeline(new KeyFrame(Duration.millis(DOT_MS),
                new KeyValue(props[i], to, Interpolator.EASE_BOTH)));
        timelines[i] = t;
        t.play();
    }

    /** Draws dot {@code i} from its animated active/hover values. */
    private void renderDot(int i) {
        double a = dotActive[i].get();
        double h = dotHover[i].get();
        Color idle = DOT_IDLE.interpolate(DOT_HOVER, h);
        Color color = idle.interpolate(DOT_ACTIVE, a);
        double width = DOT_IDLE_W + (DOT_ACTIVE_W - DOT_IDLE_W) * a;
        double idleOpacity = 0.55 + 0.45 * h;

        Region dot = dots.get(i);
        dot.setBackground(new Background(new BackgroundFill(color, new CornerRadii(99), Insets.EMPTY)));
        dot.setMinWidth(width);
        dot.setPrefWidth(width);
        dot.setMaxWidth(width);
        dot.setOpacity(idleOpacity + (1 - idleOpacity) * a);
    }

    // ------------------------------------------------------------ card clicks

    @FXML
    private void openMovie(MouseEvent event) {
        if (wasClick(event)) showMovie();
    }

    @FXML
    private void openSong(MouseEvent event) {
        if (wasClick(event)) showSong();
    }

    @FXML
    private void openCelebrity(MouseEvent event) {
        if (wasClick(event)) showCelebrity();
    }

    private void showMovie() {
        info("Movie mode", "Movie mode is coming soon — the match screen is not connected yet.");
    }

    private void showSong() {
        info("Song mode", "Song mode is coming soon — guess a song from a short audio cue.");
    }

    private void showCelebrity() {
        info("Celebrity mode", "Celebrity mode is coming soon — identify a performer from a film still.");
    }

    /**
     * A click counts only if it is a primary-button click that did not travel.
     * Scene coordinates are used because the card itself moves under the
     * pointer while the carousel is being dragged.
     */
    private boolean wasClick(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) return false;
        if (Double.isNaN(pressSceneX)) return true;
        return Math.hypot(event.getSceneX() - pressSceneX, event.getSceneY() - pressSceneY)
                < CLICK_TOLERANCE_PX;
    }

    // ----------------------------------------------------------------- logout

    @FXML
    private void handleLogout() {
        int userId=LoginController.rememberedUserId();
        // FIX: forget the saved token and the logged-in UI state first, so logout
        // works even when the database call below fails.
        LoginController.logoutRememberedSession();
        MainMenuController.userType = "guest";
        MainMenuController.currentUserId = 0;
        // Revoke the session off the UI thread, all-or-nothing.
        if (userId!=0) {

                try (Connection c = Database.getConnection()) {
                    // FIX: rollback() only works inside a transaction.
                    c.setAutoCommit(false);
                    try {
                        try (PreparedStatement ps = c.prepareStatement(
                                "UPDATE user_session SET revoked_at = ? "
                                        + "WHERE user_id = ? AND revoked_at IS NULL")) {
                            ps.setObject(1, LocalDateTime.now());
                            ps.setLong(2, userId);
                            ps.executeUpdate();
                        }
                        try(PreparedStatement ps=c.prepareStatement(
                                // FIX: newest session first, so the log uses the current one.
                                "SELECT session_id FROM user_session WHERE user_id=? ORDER BY session_id DESC LIMIT 1"
                        )){
                            ps.setInt(1,userId);
                            ResultSet rs=ps.executeQuery();
                            if(rs.next()){
                                sessionId=rs.getInt(1);
                            }

                        }
                        // FIX: session_id 0 violates the foreign key to user_session.
                        if (sessionId > 0) {
                            try (PreparedStatement ps = c.prepareStatement(
                                    "INSERT INTO account_activity_log "
                                            + "(user_id, email_attempted, event_type, failure_reason, session_id, device_info) "
                                            + "VALUES (?, ?, 'logout', NULL, ?, ?)")) {
                                ps.setInt(1, userId);
                                ps.setString(2, email);
                                ps.setLong(3, sessionId);
                                ps.setString(4, "GuessIt Desktop");
                                ps.executeUpdate();
                            }
                        }
                        c.commit();
                    } catch (Exception e) {
                        c.rollback();
                        throw e;
                    }
                } catch (Exception e) {
                    System.err.println("[logout] " + e.getMessage());
                }

        }
        // FIX: always return to the main menu, even when the database call failed.
        try {
            SceneManager.switchScene("/fxml/MainMenu.fxml");
        } catch (Exception e) {
            System.err.println("[logout] " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    private void refreshHeader() {
        boolean signedIn = AuthState.isSignedIn();
        String name = (signedIn && AuthState.username != null && !AuthState.username.isBlank())
                ? AuthState.username : GUEST_NAME;
        welcomeLabel.setText("Welcome back, " + name);
        logoutButton.setDisable(!signedIn);
    }

    private void info(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setTitle("GuessIt");
        alert.setHeaderText(title);
        alert.setGraphic(null);

        if (menuRoot.getScene() != null) {
            alert.initOwner(menuRoot.getScene().getWindow());
        }
        alert.getDialogPane().getStylesheets().addAll(menuRoot.getStylesheets());
        alert.getDialogPane().getStyleClass().add("menu-dialog");
        alert.showAndWait();
    }
}
