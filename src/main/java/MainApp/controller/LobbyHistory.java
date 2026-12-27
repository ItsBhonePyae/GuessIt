package MainApp.controller;

import MainApp.dao.MatchHistoryDao;
import MainApp.util.Skeleton;
import MainApp.tmdb.PosterStore;
import MainApp.util.Session;
import javafx.animation.AnimationTimer;
import javafx.beans.binding.Bindings;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.concurrent.Task;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * History page of the movie lobby: a horizontal rail of the last matches,
 * each drawn as a fan of the posters played, and a round-detail modal.
 *
 * <p>Only ten matches are loaded, posters are cached per file and decoded by
 * JavaFX's own background loader, and the rail glides on a short timeline so
 * scrolling stays light on the CPU.</p>
 */
final class LobbyHistory {

    private static final int RECENT_LIMIT = 10;
    private static final double FAN_POSTER_W = 148;
    private static final double FAN_POSTER_H = 222;
    private static final double FAN_SPREAD = 430;
    private static final double FAN_STEP = 78;
    private static final double FAN_HEIGHT = 320;
    private static final int MAX_FAN_POSTERS = 9;
    private static final double CARD_WIDTH = 500;

    // Elastic end-of-rail pull, same feel as the menu carousel.
    private static final double EDGE_RESISTANCE = 0.55;
    private static final double OVERSCROLL_DIM = 200;
    private static final double MAX_OVERPULL = 700;
    private static final double STRETCH_GAIN = 1.6;
    private static final double SCROLL_TAU = 0.035;
    private static final double BOUNCE_K = 420;
    private static final double BOUNCE_C = 40;

    private final ScrollPane scroll;
    private final HBox cards;
    private final Label emptyLabel;
    private final StackPane detail;
    private final VBox detailRounds;
    private final Label detailTitle;
    private final Label detailSubtitle;
    private final String contentType;
    private final String unknownTitle;

    /** One decoded image per poster file, shared by the cards and the modal. */
    private final Map<String, Image> posterCache = new HashMap<>();
    private final List<Skeleton.Shine> posterShines = new ArrayList<>();
    private final List<Skeleton.Shine> loadingShines = new ArrayList<>();
    private List<MatchHistoryDao.MatchRow> matches = List.of();
    private boolean loading;
    private Task<List<MatchHistoryDao.MatchRow>> loadTask;
    private int loadToken;
    private boolean disposed;
    private EventHandler<ScrollEvent> glideFilter;
    private double scrollTarget;
    private double scrollPos;
    private boolean scrollFollowing;
    private AnimationTimer scrollFollow;
    private double rawOver;
    private double pull;
    private double pullVelocity;
    private boolean pullSpringRunning;
    private AnimationTimer pullSpring;
    private PauseTransition pullRelease;

    LobbyHistory(ScrollPane scroll, HBox cards, Label emptyLabel,
                 StackPane detail, VBox detailRounds, Label detailTitle,
                 Label detailSubtitle, String contentType) {
        this.scroll = scroll;
        this.cards = cards;
        this.emptyLabel = emptyLabel;
        this.detail = detail;
        this.detailRounds = detailRounds;
        this.detailTitle = detailTitle;
        this.detailSubtitle = detailSubtitle;
        this.contentType = contentType == null || contentType.isBlank()
                ? "movie" : contentType.trim().toLowerCase(Locale.ROOT);
        this.unknownTitle = "song".equals(this.contentType) ? "Unknown song"
                : "celebrity".equals(this.contentType) ? "Unknown celebrity" : "Unknown movie";
        // Let the card rail at least span the viewport so it stays centered when
        // there are only a few cards, while still growing wider (and scrolling)
        // as soon as more cards than fit are added.
        cards.minWidthProperty().bind(Bindings.createDoubleBinding(
                () -> {
                    javafx.geometry.Bounds viewport = scroll.getViewportBounds();
                    return viewport == null ? 0 : viewport.getWidth();
                },
                scroll.viewportBoundsProperty()));
        installHorizontalGlide();
    }

    // ------------------------------------------------------------------
    // Page lifecycle
    // ------------------------------------------------------------------

    /** Refreshes the rail each time the history page is opened. */
    void open() {
        if (!Session.signedIn()) {
            cards.getChildren().clear();
            setEmpty("Sign in to keep and review your match history.");
            return;
        }
        reload();
    }

    boolean isDetailOpen() {
        return detail.isVisible();
    }

    void closeDetail() {
        detail.setVisible(false);
        detail.setManaged(false);
    }

    /** Stops the rail timers and drops decoded posters while the lobby is hidden. */
    void onPageHidden() {
        if (disposed) {
            return;
        }
        loadToken++;
        if (loadTask != null) {
            loadTask.cancel();
            loadTask = null;
        }
        loading = false;
        scrollFollowing = false;
        if (scrollFollow != null) {
            scrollFollow.stop();
        }
        pullSpringRunning = false;
        if (pullSpring != null) {
            pullSpring.stop();
        }
        if (pullRelease != null) {
            pullRelease.stop();
        }
        rawOver = 0;
        pull = 0;
        pullVelocity = 0;
        cards.setTranslateX(0);
        closeDetail();
        detailRounds.getChildren().clear();
        cards.getChildren().clear();
        stopSkeletons();
        matches = List.of();
        posterCache.clear();
    }

    private void stopSkeletons() {
        for (Skeleton.Shine shine : loadingShines) {
            shine.dispose();
        }
        loadingShines.clear();
        for (Skeleton.Shine shine : posterShines) {
            shine.dispose();
        }
        posterShines.clear();
    }

    void dispose() {
        if (disposed) {
            return;
        }
        onPageHidden();
        disposed = true;
        if (glideFilter != null) {
            scroll.removeEventFilter(ScrollEvent.SCROLL, glideFilter);
            glideFilter = null;
        }
        posterCache.clear();
    }

    // ------------------------------------------------------------------
    // Data
    // ------------------------------------------------------------------

    private void reload() {
        if (loading || disposed) {
            return;
        }
        loading = true;
        showLoadingSkeletons();
        int userId = Session.userId();
        final int token = ++loadToken;
        Task<List<MatchHistoryDao.MatchRow>> task = new Task<>() {
            @Override
            protected List<MatchHistoryDao.MatchRow> call() throws Exception {
                return MatchHistoryDao.recentMatches(userId, RECENT_LIMIT, contentType);
            }
        };
        loadTask = task;
        task.setOnSucceeded(event -> {
            if (token != loadToken || disposed) {
                return;
            }
            loading = false;
            loadTask = null;
            matches = task.getValue() == null ? List.of() : task.getValue();
            renderCards();
        });
        task.setOnFailed(event -> {
            if (token != loadToken || disposed) {
                return;
            }
            loading = false;
            loadTask = null;
            cards.getChildren().clear();
            for (Skeleton.Shine shine : loadingShines) {
                shine.dispose();
            }
            loadingShines.clear();
            Throwable error = task.getException();
            setEmpty("Could not load your matches"
                    + (error != null && error.getMessage() != null
                            ? ": " + error.getMessage() : "."));
        });
        Thread worker = new Thread(task, "guessit-match-history");
        worker.setDaemon(true);
        worker.start();
    }

    // ------------------------------------------------------------------
    // Card rail
    // ------------------------------------------------------------------

    private void renderCards() {
        cards.getChildren().clear();
        for (Skeleton.Shine shine : loadingShines) {
            shine.dispose();
        }
        loadingShines.clear();
        if (matches.isEmpty()) {
            setEmpty("No matches played yet - finish a game and it will show up here.");
            return;
        }
        hideEmpty();
        int index = 0;
        for (MatchHistoryDao.MatchRow match : matches) {
            VBox card = matchCard(match);
            cards.getChildren().add(card);
            animateIn(card, index++);
        }
        rawOver = 0;
        pull = 0;
        cards.setTranslateX(0);
        scroll.setHvalue(0);
    }

    /** Skeleton cards shown while the match history query is running. */
    private void showLoadingSkeletons() {
        cards.getChildren().clear();
        stopSkeletons();
        hideEmpty();
        for (int i = 0; i < 4; i++) {
            VBox card = new VBox(10);
            card.getStyleClass().add("history-card");
            card.setMinWidth(CARD_WIDTH);
            card.setPrefWidth(CARD_WIDTH);
            card.setMaxWidth(CARD_WIDTH);
            card.setOpacity(1);
            card.setTranslateY(0);
            Region header = Skeleton.line(150);
            Region fan = Skeleton.block(CARD_WIDTH - 48, FAN_HEIGHT - 84, 12);
            HBox stats = new HBox(8, Skeleton.line(86), new Region(), Skeleton.line(96));
            HBox.setHgrow(stats.getChildren().get(1), Priority.ALWAYS);
            stats.setAlignment(Pos.CENTER_LEFT);
            card.getChildren().addAll(header, fan, stats);
            loadingShines.add(Skeleton.shine(card));
            cards.getChildren().add(card);
        }
    }

    /** Cards slide in from the right, one after another from left to right. */
    private static void animateIn(Node card, int index) {
        Duration delay = Duration.millis(Math.min(index, 9) * 55.0);
        card.setOpacity(0);
        card.setTranslateX(70);

        FadeTransition fade = new FadeTransition(Duration.millis(240), card);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setDelay(delay);
        fade.setInterpolator(Interpolator.EASE_OUT);

        TranslateTransition slide = new TranslateTransition(Duration.millis(380), card);
        slide.setFromX(70);
        slide.setToX(0);
        slide.setDelay(delay);
        slide.setInterpolator(Interpolator.EASE_OUT);
        slide.setOnFinished(event -> {
            card.setTranslateX(0);
            card.setOpacity(1);
        });

        fade.play();
        slide.play();
    }

    private VBox matchCard(MatchHistoryDao.MatchRow match) {
        StackPane fan = new StackPane();
        fan.getStyleClass().add("history-fan");
        fan.setMinHeight(FAN_HEIGHT);
        fan.setPrefHeight(FAN_HEIGHT);
        fan.setMaxHeight(FAN_HEIGHT);
        fillFan(fan, match.rounds());

        Label points = new Label(String.format(Locale.US, "%,d pts", match.totalScore()));
        points.getStyleClass().add("history-card-score");
        Label correct = new Label(match.correctRounds() + "/" + match.totalRounds() + " correct");
        correct.getStyleClass().add("history-card-meta");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox stats = new HBox(8, points, spacer, correct);
        stats.setAlignment(Pos.CENTER_LEFT);

        Label date = new Label(match.endedAt());
        date.getStyleClass().add("history-card-date");
        Label rounds = new Label(match.totalRounds()
                + (match.totalRounds() == 1 ? " round" : " rounds"));
        rounds.getStyleClass().add("history-card-meta");
        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);
        HBox header = new HBox(8, date, spacer2, rounds);
        header.setAlignment(Pos.CENTER_LEFT);

        // The fan sits between two thin rows so the posters own the middle.
        VBox card = new VBox(6, header, fan, stats);
        card.getStyleClass().add("history-card");
        card.setMinWidth(CARD_WIDTH);
        card.setPrefWidth(CARD_WIDTH);
        card.setMaxWidth(CARD_WIDTH);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        card.setFocusTraversable(true);
        card.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                openDetail(match);
            }
        });
        card.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                openDetail(match);
                event.consume();
            }
        });
        Tooltip.install(card, new Tooltip("Open match details"));
        return card;
    }

    /**
     * Fans the posters out around the card centre: odd counts keep one
     * upright in the middle, even counts sit in symmetric pairs, and the
     * spacing shrinks as rounds are added so any count fits.
     */
    private void fillFan(StackPane fan, List<MatchHistoryDao.RoundRow> rounds) {
        int count = Math.min(rounds.size(), MAX_FAN_POSTERS);
        if (count == 0) {
            Label none = new Label("No rounds");
            none.getStyleClass().add("history-card-meta");
            fan.getChildren().add(none);
            return;
        }
        double middle = (count - 1) / 2.0;
        double[] positions = fanPositions(count);

        // Draw the outermost cards first so the middle one stays on top.
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            order.add(i);
        }
        order.sort(Comparator.comparingDouble(i -> -Math.abs(i - middle)));

        for (int index : order) {
            double offset = index - middle;
            MatchHistoryDao.RoundRow round = rounds.get(index);
            StackPane poster = posterCard(round.posterFile(), round.title(),
                    FAN_POSTER_W, FAN_POSTER_H);
            poster.setTranslateX(positions[index]);
            poster.setTranslateY(Math.abs(offset) * 2);
            poster.setRotate(offset * 3);
            fan.getChildren().add(poster);
        }
    }

    /**
     * Horizontal centres of the fan, always symmetric.
     *
     * <p>Odd counts keep one card in the middle with equal steps each side.
     * Even counts have no middle: the two centre cards meet at the centre
     * (instead of overlapping, which visually leans the fan to one side) and
     * the other pairs spread out to the same outer edge as an odd fan.</p>
     */
    static double[] fanPositions(int count) {
        double[] positions = new double[count];
        if (count <= 0) {
            return positions;
        }
        if (count % 2 == 1) {
            double middle = (count - 1) / 2.0;
            double step = count <= 1 ? 0
                    : Math.min(FAN_STEP, (FAN_SPREAD - FAN_POSTER_W) / (count - 1));
            for (int i = 0; i < count; i++) {
                positions[i] = (i - middle) * step;
            }
        } else {
            int pairs = count / 2;
            double inner = FAN_POSTER_W / 2;
            double outer = (FAN_SPREAD - FAN_POSTER_W) / 2;
            double spacing = pairs <= 1 ? 0 : (outer - inner) / (pairs - 1);
            for (int p = 0; p < pairs; p++) {
                double distance = inner + p * spacing;
                positions[pairs - 1 - p] = -distance;
                positions[pairs + p] = distance;
            }
        }
        return positions;
    }

    private StackPane posterCard(String posterFile, String title, double width, double height) {
        StackPane holder = new StackPane();
        holder.getStyleClass().add("history-poster");
        holder.setMinSize(width, height);
        holder.setPrefSize(width, height);
        holder.setMaxSize(width, height);
        Rectangle clip = new Rectangle(width, height);
        clip.setArcWidth(12);
        clip.setArcHeight(12);
        holder.setClip(clip);

        Image image = poster(posterFile);
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setFitWidth(width);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            posterShines.add(Skeleton.attachImage(holder, view, image));
        } else {
            Label fallback = new Label(initials(title));
            fallback.getStyleClass().add("history-poster-letter");
            holder.getChildren().add(fallback);
            holder.getStyleClass().add("history-poster-empty");
        }
        Tooltip.install(holder, new Tooltip(title == null || title.isBlank()
                ? unknownTitle : title));
        return holder;
    }

    /**
     * Poster decoded by JavaFX's background loader, cached per file so
     * repeated movies share one image (and one texture).
     */
    private Image poster(String posterFile) {
        if (posterFile == null || posterFile.isBlank()) {
            return null;
        }
        if (posterCache.containsKey(posterFile)) {
            return posterCache.get(posterFile);
        }
        Image image = null;
        File file = PosterStore.localFile(posterFile);
        if (file != null && file.isFile()) {
            image = new Image(file.toURI().toString(),
                    FAN_POSTER_W * 2, FAN_POSTER_H * 2, true, true, true);
        }
        posterCache.put(posterFile, image);
        return image;
    }

    // ------------------------------------------------------------------
    // Round detail modal
    // ------------------------------------------------------------------

    private void openDetail(MatchHistoryDao.MatchRow match) {
        detailTitle.setText("Match #" + match.matchId());
        detailSubtitle.setText(match.endedAt()
                + "  ·  " + match.correctRounds() + " of " + match.totalRounds() + " correct"
                + "  ·  " + match.totalScore() + " pts");

        detailRounds.getChildren().clear();
        if (match.rounds().isEmpty()) {
            Label none = new Label("No rounds recorded for this match.");
            none.getStyleClass().add("history-empty");
            detailRounds.getChildren().add(none);
        } else {
            for (MatchHistoryDao.RoundRow round : match.rounds()) {
                detailRounds.getChildren().add(roundRow(round));
            }
        }

        detail.setVisible(true);
        detail.setManaged(true);
        FadeTransition fade = new FadeTransition(Duration.millis(160), detail);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
    }

    private GridPane roundRow(MatchHistoryDao.RoundRow round) {
        GridPane row = new GridPane();
        row.getStyleClass().add("history-detail-row");
        row.getColumnConstraints().addAll(
                percent(8), percent(46), percent(16), percent(15), percent(15));

        Label number = new Label(String.valueOf(round.roundNumber()));
        number.getStyleClass().add("history-detail-number");

        StackPane thumb = posterCard(round.posterFile(), round.title(), 40, 60);
        Label movie = new Label(round.title() == null || round.title().isBlank()
                ? unknownTitle : round.title());
        movie.getStyleClass().add("history-detail-movie");
        HBox movieCell = new HBox(10, thumb, movie);
        movieCell.setAlignment(Pos.CENTER_LEFT);

        Label result = new Label(round.correct() ? "Correct"
                : round.skipped() ? "Skipped" : "Missed");
        result.getStyleClass().addAll("history-result",
                round.correct() ? "history-result-win" : "history-result-loss");

        Label points = new Label(round.points() > 0 ? "+" + round.points() : "0");
        points.getStyleClass().add("history-detail-points");

        Label time = new Label(formatDuration(round.timeTakenMs()));
        time.getStyleClass().add("history-detail-time");

        row.add(number, 0, 0);
        row.add(movieCell, 1, 0);
        row.add(result, 2, 0);
        row.add(points, 3, 0);
        row.add(time, 4, 0);
        return row;
    }

    private static ColumnConstraints percent(double width) {
        ColumnConstraints constraints = new ColumnConstraints();
        constraints.setPercentWidth(width);
        return constraints;
    }

    private static String formatDuration(Integer millis) {
        if (millis == null || millis <= 0) {
            return "—";
        }
        int seconds = millis / 1000;
        return seconds >= 60
                ? (seconds / 60) + "m " + (seconds % 60) + "s"
                : seconds + "s";
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Wheel and trackpad scrolling ease the rail toward a target every frame,
     * and pulling past either end stretches it against a rubber band that
     * springs back - the same feel as the menu carousel.
     */
    private void installHorizontalGlide() {
        glideFilter = event -> {
            // Trackpads send horizontal gestures as deltaX, wheels use deltaY.
            double delta = Math.abs(event.getDeltaX()) > Math.abs(event.getDeltaY())
                    ? event.getDeltaX() : event.getDeltaY();
            if (delta == 0 || scroll.getContent() == null) {
                return;
            }
            event.consume();
            double content = scroll.getContent().getBoundsInLocal().getWidth();
            double viewport = scroll.getViewportBounds().getWidth();
            double span = content - viewport;
            if (span <= 1) {
                // Everything fits: only the end stretch can react.
                stretchBy(-delta * STRETCH_GAIN);
                return;
            }
            if (!scrollFollowing) {
                scrollPos = scroll.getHvalue();
                scrollTarget = scrollPos;
            }
            double min = scroll.getHmin();
            double max = scroll.getHmax();
            double wanted = scrollTarget - delta * 2.2 / span;
            if (wanted < min) {
                stretchBy((wanted - min) * span * STRETCH_GAIN);
                wanted = min;
            } else if (wanted > max) {
                stretchBy((wanted - max) * span * STRETCH_GAIN);
                wanted = max;
            }
            scrollTarget = wanted;
            startScrollFollow();
        };
        scroll.addEventFilter(ScrollEvent.SCROLL, glideFilter);
    }

    /** One shared frame loop eases hvalue toward the wheel target. */
    private void startScrollFollow() {
        if (scrollFollow == null) {
            scrollFollow = new AnimationTimer() {
                private long last;

                @Override
                public void handle(long now) {
                    if (last == 0) {
                        last = now;
                        return;
                    }
                    double dt = Math.min(0.033, (now - last) / 1e9);
                    last = now;
                    scrollPos += (scrollTarget - scrollPos)
                            * (1 - Math.exp(-dt / SCROLL_TAU));
                    if (Math.abs(scrollTarget - scrollPos) < 0.0004) {
                        scrollPos = scrollTarget;
                        scroll.setHvalue(scrollPos);
                        scrollFollowing = false;
                        stop();
                        last = 0;
                        return;
                    }
                    scroll.setHvalue(scrollPos);
                }
            };
        }
        if (!scrollFollowing) {
            scrollFollowing = true;
            scrollFollow.start();
        }
    }

    /** Adds {@code px} past the end (signed) and shows the damped pull. */
    private void stretchBy(double px) {
        if (Math.abs(px) < 0.01) {
            return;
        }
        if (pullSpringRunning) {
            pullSpring.stop();
            pullSpringRunning = false;
            rawOver = unrubber(pull);
        }
        rawOver = Math.max(-MAX_OVERPULL, Math.min(MAX_OVERPULL, rawOver + px));
        pull = rubber(rawOver);
        cards.setTranslateX(-pull);
        scheduleRelease();
    }

    private void scheduleRelease() {
        if (pullRelease == null) {
            pullRelease = new PauseTransition(Duration.millis(90));
            pullRelease.setOnFinished(event -> startPullSpring());
        }
        pullRelease.playFromStart();
    }

    private void startPullSpring() {
        if (pullSpring == null) {
            pullSpring = new AnimationTimer() {
                private long last;

                @Override
                public void handle(long now) {
                    if (last == 0) {
                        last = now;
                        return;
                    }
                    double dt = Math.min(0.033, (now - last) / 1e9);
                    last = now;
                    pullVelocity += (-BOUNCE_K * pull - BOUNCE_C * pullVelocity) * dt;
                    pull += pullVelocity * dt;
                    if (Math.abs(pull) < 0.4 && Math.abs(pullVelocity) < 20) {
                        pull = 0;
                        pullVelocity = 0;
                        rawOver = 0;
                        cards.setTranslateX(0);
                        pullSpringRunning = false;
                        stop();
                        last = 0;
                        return;
                    }
                    cards.setTranslateX(-pull);
                }
            };
        }
        pullVelocity = 0;
        pullSpringRunning = true;
        pullSpring.start();
    }

    /** Damped rubber band: the pull approaches {@link #OVERSCROLL_DIM} forever. */
    private static double rubber(double over) {
        if (over == 0) {
            return 0;
        }
        double amount = Math.abs(over);
        double shown = OVERSCROLL_DIM
                * (1 - 1 / (amount * EDGE_RESISTANCE / OVERSCROLL_DIM + 1));
        return Math.copySign(shown, over);
    }

    /** Inverse of {@link #rubber}, used when a new pull interrupts the spring. */
    private static double unrubber(double shown) {
        double s = Math.min(Math.abs(shown), OVERSCROLL_DIM * 0.9);
        double raw = (s / (1 - s / OVERSCROLL_DIM)) / EDGE_RESISTANCE;
        return Math.copySign(raw, shown);
    }

    private void setEmpty(String text) {
        emptyLabel.setText(text);
        emptyLabel.setVisible(true);
        emptyLabel.setManaged(true);
    }

    private void hideEmpty() {
        emptyLabel.setVisible(false);
        emptyLabel.setManaged(false);
    }

    private static String initials(String title) {
        if (title == null || title.isBlank()) {
            return "?";
        }
        StringBuilder out = new StringBuilder();
        for (String word : title.trim().split("\\s+")) {
            if (out.length() == 2) {
                break;
            }
            out.append(word.substring(0, 1).toUpperCase(Locale.ROOT));
        }
        return out.isEmpty() ? "?" : out.toString();
    }
}
