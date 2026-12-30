package MainApp.controller;

import MainApp.model.QuestionOption;
import MainApp.util.CelebrityPlayMusic;
import MainApp.util.PageLifecycle;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.RotateTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.CacheHint;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.effect.DropShadow;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Celebrity round screen (PlayCelebrity.fxml): the same round engine as
 * {@link MoviePlay}, but the media area shows a still celebrity picture
 * ({@code guessImage}) over a background image instead of a video.
 *
 * <p>The celebrity picture is supplied from outside, e.g. after reading a row
 * from the database: {@code play.setGuessImage(image);}</p>
 */
public class CelebrityPlay implements PageLifecycle {

    // ------------------------------------------------------------------
    //  Game rules - same numbers as MoviePlay
    // ------------------------------------------------------------------
    private static final int BASE_POINTS = 10_000;
    private static final int DEFAULT_ROUND_SECONDS = 60;
    private static final int HINT_COST = 1_500;

    private static final String MODE_CHOICE = "multiple_choice";
    private static final String MODE_SEARCH = "search";

    /** The guess picture covers this share of the media area (smaller than the background). */
    private static final double GUESS_IMAGE_RATIO = 0.65;
    /** Rounded corner radius of the celebrity card. */
    private static final double GUESS_CARD_RADIUS = 24;

    /** Everything the game host passes in before a round starts. */
    public record RoundConfig(
            long roundId,
            int roundNumber,
            int totalRounds,
            String mode,
            List<String> hints,
            List<QuestionOption> options,
            List<String> suggestions,
            int contentId,
            long cacheId,
            int seconds,
            int currentStreak,
            AnswerValidator validator) {
    }

    /** The game flow implements this to react to what the player does. All methods are optional. */
    public interface RoundListener {
        default void onLeave() {}
        default void onChooseAnswer(int pointsAvailable, int sceneNumber, int secondsLeft) {}
        default void onSkip() {}
        default void onTimeUp() {}
        /** Called when the player presses "Next round" after seeing the answer. */
        default void onRoundComplete(GameRoundResult result) {}
    }

    // ------------------------------------------------------------------
    //  FXML - only the components PlayCelebrity.fxml really has
    // ------------------------------------------------------------------
    @FXML private BorderPane rootPane, topBar, controlsBar;
    @FXML private VBox stage, mediaBorder, answerCard;
    @FXML private Button leaveButton, chooseAnswerButton, skipTextButton, hintButton,
            submitSearchButton, nextRoundButton;
    @FXML private Label lblRound, lblGameContent, lblTimer, lblPointPerRound, lblStreak,
            lblPenaltyToast, lblLimitHint, lblHint, lblAnswerPrompt, lblAnswerSub,
            lblAnswerFeedback, lblPerfect, countdownLabel;
    @FXML private Pane clapperBar, confettiLayer;
    @FXML private Region clapperBase, clapperShade, clapperFlash;
    @FXML private SVGPath clapperStripes;
    @FXML private Line clapperTopline;
    @FXML private StackPane mediaStack, loadingBox, answerOverlay, countdownOverlay;
    @FXML private ImageView bgImage, guessImage;
    @FXML private Circle loadingRing;
    @FXML private GridPane choiceGrid;
    @FXML private HBox searchBox;
    @FXML private TextField searchField;
    @FXML private ListView<String> suggestionList;
    @FXML private StackPane pageRoot;
    @FXML private Slider volumeSlider;

    // ------------------------------------------------------------------
    //  State
    // ------------------------------------------------------------------
    private RoundListener listener = new RoundListener() {};
    private RoundConfig config;
    private List<String> hints = List.of();
    private int hintIndex;
    private String mode = MODE_SEARCH;
    private String revealedAnswerTitle = "";
    private AnswerValidator answerValidator;
    private Integer selectedPosition;
    private String selectedGuess;
    private final List<QuestionOption> roundOptions = new ArrayList<>();
    private int pointsAvailable = BASE_POINTS;
    private int secondsLeft = DEFAULT_ROUND_SECONDS;
    private int secondsPerRound = DEFAULT_ROUND_SECONDS;
    private int currentStreak;
    private boolean roundLocked = true;  // true = nothing can be pressed (no round / time up / answering)
    private boolean answered;
    private GameRoundResult lastResult;
    private long roundStartNanos;
    private List<String> suggestions = List.of();
    private boolean fillingFromSuggestion;
    private boolean disposed;

    private final IntegerProperty displayedPoints = new SimpleIntegerProperty(BASE_POINTS);
    private Timeline roundTimer, pointsTween;
    private RotateTransition ringSpin;
    private ParallelTransition toastAnim;
    // Slow floating of the celebrity picture until the round is answered.
    private ParallelTransition floatAnim;
    private double lastClapperWidth = -1;

    // 3-2-1 countdown that holds the round before it starts.
    private final GaussianBlur countdownBlur = new GaussianBlur(26);
    private Timeline countdownTimeline;
    private boolean countdownActive;
    /** In the how-to-play tour the clock loops instead of ending the demo round. */
    private boolean tutorialTimer;

    // ==================================================================
    //  Init
    // ==================================================================
    @FXML
    public void initialize() {
        // Scoped class so Celebrity Play buttons can follow the app theme
        // without changing the Movie Play layout.
        if (pageRoot != null && !pageRoot.getStyleClass().contains("celebrity-play")) {
            pageRoot.getStyleClass().add("celebrity-play");
        }
        // Background lofi music volume (shared across the rounds of a match).
        if (volumeSlider != null) {
            volumeSlider.setValue(CelebrityPlayMusic.volume());
            volumeSlider.valueProperty().addListener((o, oldValue, newValue) ->
                    CelebrityPlayMusic.setVolume(newValue.intValue()));
        }
        // Background picture for this screen.
        bgImage.setImage(new Image(getClass().getResource(
                "/assets/backgrounds/Gemini_Generated_Image.jpeg").toExternalForm()));
        bgImage.setPreserveRatio(false);
        // Responsive background: fill the media area but keep the picture's own
        // ratio (cover: the extra edge is cropped, never stretched).
        mediaStack.widthProperty().addListener((o, a, b) -> fitBackground());
        mediaStack.heightProperty().addListener((o, a, b) -> fitBackground());
        Platform.runLater(this::fitBackground);

        // The guess picture is centered on the background and stays smaller.
        // Only the height is set: the width then follows the photo's own ratio,
        // so the node is exactly the picture (ImageView would otherwise keep
        // the whole fit box and letterbox a portrait photo inside it).
        guessImage.setPreserveRatio(true);
        guessImage.setFitWidth(0);
        guessImage.fitHeightProperty().bind(mediaStack.heightProperty().multiply(GUESS_IMAGE_RATIO));

        // Card look: soft rounded corners clipped to the picture's real size
        // (not the fit box, which can be wider than a portrait photo) plus a shadow.
        Rectangle cardClip = new Rectangle();
        cardClip.setArcWidth(GUESS_CARD_RADIUS * 2);
        cardClip.setArcHeight(GUESS_CARD_RADIUS * 2);
        cardClip.widthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> guessImage.getLayoutBounds().getWidth(), guessImage.layoutBoundsProperty()));
        cardClip.heightProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> guessImage.getLayoutBounds().getHeight(), guessImage.layoutBoundsProperty()));
        guessImage.setClip(cardClip);

        DropShadow cardShadow = new DropShadow(javafx.scene.effect.BlurType.GAUSSIAN,
                javafx.scene.paint.Color.rgb(0, 0, 0, 0.55), 26, 0.25, 0, 10);
        guessImage.setEffect(cardShadow);

        buildClapper();
        buildTimers();

        displayedPoints.addListener((o, a, v) ->
                lblPointPerRound.setText(String.format(Locale.US, "%,d points available", v.intValue())));
        lblPointPerRound.setText(String.format(Locale.US, "%,d points available", BASE_POINTS));
        lblStreak.setText("Streak 0");
        updateHintButton();
        answerOverlay.setVisible(false);
        answerOverlay.setManaged(false);
        lblPerfect.setVisible(false);
        lblHint.setVisible(false);
        lblLimitHint.setOpacity(0);

        suggestionList.setItems(FXCollections.observableArrayList());
        suggestionList.getSelectionModel().selectedItemProperty().addListener((o, old, selected) -> {
            if (selected == null || fillingFromSuggestion) return;
            fillingFromSuggestion = true;
            searchField.setText(selected);
            searchField.positionCaret(selected.length());
            hideSuggestions();
            fillingFromSuggestion = false;
        });
        searchField.textProperty().addListener((o, old, typed) -> {
            if (!fillingFromSuggestion) updateSuggestions(typed);
        });
        searchField.setOnKeyPressed(event -> {
            switch (event.getCode()) {
                case DOWN -> {
                    if (!suggestionList.isVisible() || suggestionList.getItems().isEmpty()) return;
                    suggestionList.getSelectionModel().selectNext();
                    event.consume();
                }
                case UP -> {
                    if (!suggestionList.isVisible() || suggestionList.getItems().isEmpty()) return;
                    suggestionList.getSelectionModel().selectPrevious();
                    event.consume();
                }
                case ESCAPE -> hideSuggestions();
                case ENTER -> {
                    String selected = suggestionList.getSelectionModel().getSelectedItem();
                    if (suggestionList.isVisible() && selected != null) {
                        fillingFromSuggestion = true;
                        searchField.setText(selected);
                        searchField.positionCaret(selected.length());
                        fillingFromSuggestion = false;
                        hideSuggestions();
                        event.consume();
                    }
                }
                default -> { }
            }
        });

        ringSpin = new RotateTransition(Duration.seconds(2.4), loadingRing);
        ringSpin.setByAngle(360);
        ringSpin.setInterpolator(Interpolator.LINEAR);
        ringSpin.setCycleCount(Animation.INDEFINITE);

        // No video to wait for: the spinner starts hidden.
        loadingBox.setVisible(false);

        refreshButtons();
        Platform.runLater(this::playIntro);
    }

    /**
     * Fills the media area with the background picture, cropping instead of
     * stretching. The viewport has the area's aspect ratio, so the image is
     * scaled by the same factor in both directions and never distorts.
     */
    private void fitBackground() {
        Image image = bgImage.getImage();
        double width = mediaStack.getWidth();
        double height = mediaStack.getHeight();
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0
                || width <= 0 || height <= 0) {
            return;
        }
        double scale = Math.max(width / image.getWidth(), height / image.getHeight());
        double viewWidth = width / scale;
        double viewHeight = height / scale;
        bgImage.setViewport(new javafx.geometry.Rectangle2D(
                (image.getWidth() - viewWidth) / 2,
                (image.getHeight() - viewHeight) / 2,
                viewWidth, viewHeight));
        bgImage.setFitWidth(width);
        bgImage.setFitHeight(height);
    }

    private void buildClapper() {
        Rectangle clip = new Rectangle(0, 30);
        clip.widthProperty().bind(clapperBar.widthProperty());
        clapperBar.setClip(clip);
        clapperBase.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperShade.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperFlash.prefWidthProperty().bind(clapperBar.widthProperty());
        clapperTopline.endXProperty().bind(clapperBar.widthProperty());
        clapperBar.widthProperty().addListener((o, a, w) -> {
            double nw = w.doubleValue();
            if (Math.abs(nw - lastClapperWidth) < 2) return; // skip tiny changes
            lastClapperWidth = nw;
            clapperStripes.setContent(stripePath(nw));
        });
    }

    /** Slanted clapper stripes, same pattern as the old hard-coded SVG, but for any width. */
    private static String stripePath(double width) {
        StringBuilder sb = new StringBuilder();
        for (double x = -39; x < width + 54; x += 54) {
            sb.append("M ").append(x).append(" 0 L ").append(x + 28.08).append(" 0 L ")
                    .append(x + 13.08).append(" 28 L ").append(x - 15).append(" 28 Z ");
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    //  Public API (same shape as MoviePlay)
    // ------------------------------------------------------------------
    public void setListener(RoundListener l) { this.listener = (l == null) ? new RoundListener() {} : l; }

    public int getPointsAvailable() { return pointsAvailable; }

    /** There are no video scenes here; kept so a host can use both screens the same way. */
    public int getSceneNumber() { return 1; }

    /** Shows the celebrity picture for the current round (e.g. loaded from the database). */
    public void setGuessImage(Image image) {
        guessImage.setImage(image);
        // Keep the photo's own ratio; the height drives the size.
        guessImage.setPreserveRatio(true);
        guessImage.setFitWidth(0);
    }

    /** Starts a round: resets points + timer, plays the clapper animation. */
    public void startRound(RoundConfig cfg) {
        config = cfg;
        hints = cfg.hints() == null ? List.of() : List.copyOf(cfg.hints());
        hintIndex = 0;
        mode = MODE_CHOICE.equals(cfg.mode()) ? MODE_CHOICE : MODE_SEARCH;
        revealedAnswerTitle = "";
        answerValidator = cfg.validator();
        selectedPosition = null;
        selectedGuess = null;
        suggestions = cfg.suggestions() == null ? List.of() : List.copyOf(cfg.suggestions());
        currentStreak = cfg.currentStreak();
        secondsPerRound = cfg.seconds() > 0 ? cfg.seconds() : DEFAULT_ROUND_SECONDS;
        secondsLeft = secondsPerRound;
        pointsAvailable = BASE_POINTS;
        roundLocked = false;
        answered = false;
        lastResult = null;
        roundStartNanos = System.nanoTime();

        swapText(lblRound, "Round " + cfg.roundNumber() + " of " + cfg.totalRounds());
        lblStreak.setText("Streak " + currentStreak);
        if (pointsTween != null) pointsTween.stop();
        displayedPoints.set(BASE_POINTS);
        lblPointPerRound.getStyleClass().remove("points-hit");
        updateTimerLabel();
        lblTimer.getStyleClass().remove("timer-urgent");
        lblHint.setVisible(false);
        lblPerfect.setVisible(false);
        hideAnswerOverlay();
        hideSuggestions();
        buildChoices(cfg.options());
        updateHintButton();
        nextRoundButton.setText(cfg.roundNumber() >= cfg.totalRounds() ? "See results" : "Next round");

        playClap();
        startFloating();
        if (cfg.roundNumber() <= 1) {
            // Only the first round of a match gets the 3-2-1 countdown.
            startCountdown();
        } else {
            roundTimer.playFromStart();
        }
        // FIX: the buttons were only refreshed by the countdown. From round 2 on
        // there is no countdown, so they stayed disabled from initialize().
        refreshButtons();
    }

    /** Slow, smooth up/down + side drift of the guess picture until it is answered. */
    private void startFloating() {
        stopFloating();
        guessImage.setTranslateX(0);
        guessImage.setTranslateY(0);

        TranslateTransition upDown = new TranslateTransition(Duration.seconds(3.6), guessImage);
        upDown.setFromY(0);
        upDown.setToY(-16);
        upDown.setInterpolator(Interpolator.EASE_BOTH);
        upDown.setAutoReverse(true);
        upDown.setCycleCount(Animation.INDEFINITE);

        TranslateTransition sideToSide = new TranslateTransition(Duration.seconds(5.4), guessImage);
        sideToSide.setFromX(-8);
        sideToSide.setToX(8);
        sideToSide.setInterpolator(Interpolator.EASE_BOTH);
        sideToSide.setAutoReverse(true);
        sideToSide.setCycleCount(Animation.INDEFINITE);

        floatAnim = new ParallelTransition(upDown, sideToSide);
        floatAnim.play();
    }

    private void stopFloating() {
        if (floatAnim != null) {
            floatAnim.stop();
            floatAnim = null;
        }
        guessImage.setTranslateX(0);
        guessImage.setTranslateY(0);
    }

    /** Freezes the timer (e.g. while the answer picker is open). */
    public void pauseRound() {
        roundLocked = true;
        roundTimer.pause();
        refreshButtons();
    }

    public void resumeRound() {
        roundLocked = false;
        roundTimer.play();
        refreshButtons();
    }

    /** Ends the 3-2-1 intro immediately (used by the how-to-play tour). */
    public void skipCountdown() {
        if (countdownActive) {
            finishCountdown();
        }
    }

    /** Lets the how-to-play timer tick from 1:00 and loop instead of ending the demo. */
    public void setTutorialTimer(boolean tutorial) {
        this.tutorialTimer = tutorial;
    }

    @Override
    public void onPageHidden() {
        dispose();
    }

    /** Releases the timers. Call this when the screen is closed. */
    @Override
    public void dispose() {
        if (disposed) return;
        disposed = true;
        stopFloating();
        if (roundTimer != null) roundTimer.stop();
        if (countdownTimeline != null) countdownTimeline.stop();
        if (pointsTween != null) pointsTween.stop();
        if (ringSpin != null) ringSpin.stop();
        if (toastAnim != null) toastAnim.stop();
    }

    // ------------------------------------------------------------------
    //  3-2-1 countdown
    // ------------------------------------------------------------------
    private void startCountdown() {
        countdownActive = true;
        roundLocked = true;
        refreshButtons();

        countdownOverlay.setVisible(true);
        countdownOverlay.setManaged(true);
        rootPane.setCache(true);
        rootPane.setCacheHint(CacheHint.SPEED);
        rootPane.setEffect(countdownBlur);

        if (countdownTimeline != null) countdownTimeline.stop();
        countdownTimeline = new Timeline(
                new KeyFrame(Duration.ZERO, e -> showCountdownNumber("3")),
                new KeyFrame(Duration.seconds(1), e -> showCountdownNumber("2")),
                new KeyFrame(Duration.seconds(2), e -> showCountdownNumber("1")),
                new KeyFrame(Duration.seconds(3), e -> finishCountdown()));
        countdownTimeline.playFromStart();
    }

    private void showCountdownNumber(String text) {
        countdownLabel.setText(text);
        countdownLabel.setOpacity(1);
        countdownLabel.setScaleX(0.55);
        countdownLabel.setScaleY(0.55);

        ScaleTransition pop = new ScaleTransition(Duration.millis(260), countdownLabel);
        pop.setFromX(0.55);
        pop.setFromY(0.55);
        pop.setToX(1);
        pop.setToY(1);
        pop.setInterpolator(Interpolator.EASE_OUT);

        FadeTransition fade = new FadeTransition(Duration.millis(420), countdownLabel);
        fade.setFromValue(1);
        fade.setToValue(0);
        fade.setDelay(Duration.millis(480));

        new ParallelTransition(pop, fade).play();
    }

    /** Lifts the blur, starts the clock. */
    private void finishCountdown() {
        if (!countdownActive) return;
        countdownActive = false;
        countdownOverlay.setVisible(false);
        countdownOverlay.setManaged(false);
        rootPane.setEffect(null);
        rootPane.setCache(false);

        roundLocked = false;
        refreshButtons();

        roundStartNanos = System.nanoTime();
        roundTimer.playFromStart();
    }

    // ------------------------------------------------------------------
    //  Buttons
    // ------------------------------------------------------------------
    @FXML
    private void clickChooseAnswer() {
        if (roundLocked || answered) return;
        listener.onChooseAnswer(pointsAvailable, 1, secondsLeft);
        // Keep the clock running while the answer picker is open; only lock
        // the background controls behind the overlay.
        roundLocked = true;
        refreshButtons();
        openAnswerOverlay();
    }

    @FXML
    private void clickHint() {
        if (roundLocked || answered || hintIndex >= hints.size()) return;
        String hint = hints.get(hintIndex++);
        applyPenalty(HINT_COST);
        lblHint.setText("Hint " + hintIndex + ": " + hint);
        lblHint.setVisible(true);
        lblHint.setOpacity(0);
        fadeTo(lblHint, 1, 200, null);
        updateHintButton();
    }

    @FXML
    private void clickSubmitSearch() {
        if (roundLocked && !answerOverlay.isVisible()) return;
        if (answered) return;
        String guess = searchField.getText();
        if (guess == null || guess.isBlank()) {
            shake(searchField);
            return;
        }
        submitAnswer(guess.trim());
    }

    @FXML
    private void clickNextRound() {
        if (lastResult == null) return;
        GameRoundResult result = lastResult;
        lastResult = null;
        listener.onRoundComplete(result);
    }

    @FXML
    private void clickSkip() {
        if (roundLocked || answered) return;
        listener.onSkip();
        finishRound(false, true, false, null);
    }

    @FXML
    private void clickLeave() {
        RoundListener active = listener;
        dispose();
        active.onLeave();
    }

    // ------------------------------------------------------------------
    //  Points + round timer
    // ------------------------------------------------------------------
    private void applyPenalty(int cost) {
        int newPts = Math.max(0, pointsAvailable - cost);
        int lost = pointsAvailable - newPts;
        animatePoints(pointsAvailable, newPts);
        pointsAvailable = newPts;
        if (lost > 0) {
            showToast("-" + String.format(Locale.US, "%,d", lost));
            lblPointPerRound.getStyleClass().remove("points-hit");
            lblPointPerRound.getStyleClass().add("points-hit");
            PauseTransition p = new PauseTransition(Duration.millis(700));
            p.setOnFinished(e -> lblPointPerRound.getStyleClass().remove("points-hit"));
            p.play();
            pulse(lblPointPerRound, 1.15);
        }
    }

    private void animatePoints(int from, int to) {
        if (pointsTween != null) pointsTween.stop();
        displayedPoints.set(from);
        pointsTween = new Timeline(new KeyFrame(Duration.millis(650),
                new KeyValue(displayedPoints, to, Interpolator.EASE_OUT)));
        pointsTween.play();
    }

    private void buildTimers() {
        roundTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> onSecond()));
        roundTimer.setCycleCount(Animation.INDEFINITE);
    }

    private void onSecond() {
        secondsLeft--;
        if (secondsLeft <= 0 && tutorialTimer) {
            secondsLeft = secondsPerRound;
            lblTimer.getStyleClass().remove("timer-urgent");
        }
        updateTimerLabel();
        if (secondsLeft <= 10 && secondsLeft > 0) {
            if (!lblTimer.getStyleClass().contains("timer-urgent")) lblTimer.getStyleClass().add("timer-urgent");
            pulse(lblTimer, 1.18);
        }
        if (secondsLeft <= 0) timeUp();
    }

    private void timeUp() {
        shake(lblTimer);
        listener.onTimeUp();
        finishRound(false, false, true, null);
    }

    private void updateTimerLabel() {
        lblTimer.setText(String.format("%d:%02d", secondsLeft / 60, secondsLeft % 60));
    }

    // ------------------------------------------------------------------
    //  Answer overlay (multiple choice / typed answer)
    // ------------------------------------------------------------------
    private void openAnswerOverlay() {
        boolean mc = MODE_CHOICE.equals(mode);
        choiceGrid.setVisible(mc);
        choiceGrid.setManaged(mc);
        searchBox.setVisible(!mc);
        searchBox.setManaged(!mc);

        for (Node node : choiceGrid.getChildren()) {
            node.getStyleClass().removeAll("choice-correct", "choice-wrong");
            node.setDisable(false);
        }
        searchField.setDisable(false);
        submitSearchButton.setDisable(false);

        lblAnswerFeedback.setText("");
        lblAnswerFeedback.getStyleClass().removeAll("feedback-good", "feedback-bad");
        lblAnswerPrompt.setText("Which celebrity is this?");
        lblAnswerSub.setText(mc ? "Pick one answer" : "Type the name and press Enter");
        nextRoundButton.setVisible(false);
        nextRoundButton.setManaged(false);

        answerOverlay.setVisible(true);
        answerOverlay.setManaged(true);
        answerOverlay.setOpacity(0);
        fadeTo(answerOverlay, 1, 160, null);
        if (!mc) {
            searchField.clear();
            Platform.runLater(searchField::requestFocus);
        }
    }

    private void hideAnswerOverlay() {
        hideSuggestions();
        answerOverlay.setVisible(false);
        answerOverlay.setManaged(false);
    }

    /** Live autocomplete for the typed-answer mode. */
    private void updateSuggestions(String typed) {
        if (typed == null || typed.isBlank() || suggestions.isEmpty()) {
            hideSuggestions();
            return;
        }
        String query = searchKey(typed);
        List<String> starts = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        for (String title : suggestions) {
            String key = searchKey(title);
            if (key.startsWith(query) && !starts.contains(title)) starts.add(title);
            else if (key.contains(query) && !contains.contains(title)) contains.add(title);
        }
        List<String> matches = new ArrayList<>(starts);
        matches.addAll(contains);
        if (matches.size() > 6) matches = new ArrayList<>(matches.subList(0, 6));
        if (matches.isEmpty()) {
            hideSuggestions();
            return;
        }
        suggestionList.setItems(FXCollections.observableArrayList(matches));
        suggestionList.setVisible(true);
        suggestionList.setManaged(true);
        suggestionList.setPrefHeight(Math.min(6, matches.size()) * 30 + 8);
        suggestionList.getSelectionModel().clearSelection();
    }

    private void hideSuggestions() {
        if (suggestionList == null) return;
        suggestionList.setVisible(false);
        suggestionList.setManaged(false);
        suggestionList.getSelectionModel().clearSelection();
    }

    private static String searchKey(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }

    private void buildChoices(List<QuestionOption> options) {
        choiceGrid.getChildren().clear();
        roundOptions.clear();
        if (options != null) {
            java.util.Set<Integer> seenPositions = new java.util.HashSet<>();
            java.util.Set<String> seenTitles = new java.util.HashSet<>();
            for (QuestionOption option : options) {
                if (option == null || option.position() <= 0
                        || option.title() == null || option.title().isBlank()) {
                    continue;
                }
                String key = normalize(option.title());
                if (!seenPositions.add(option.position()) || !seenTitles.add(key)) {
                    continue;
                }
                roundOptions.add(option);
                if (roundOptions.size() >= 6) {
                    break;
                }
            }
        }

        int index = 0;
        for (QuestionOption option : roundOptions) {
            String label = option.title();
            if (option.subtitle() != null && !option.subtitle().isBlank()) {
                label = label + "\n" + option.subtitle();
            }
            Button button = new Button(label);
            button.setMaxWidth(Double.MAX_VALUE);
            button.getStyleClass().add("answer-choice");
            button.setOnAction(e -> submitOption(option));
            GridPane.setHgrow(button, Priority.ALWAYS);
            choiceGrid.add(button, index % 2, index / 2);
            index++;
        }
    }

    private void submitOption(QuestionOption option) {
        if (answered || !answerOverlay.isVisible() || option == null) return;
        if (answerValidator == null) {
            finishRound(false, false, false, option.title());
            return;
        }
        AnswerValidator.Result result = answerValidator.verify(option.position(), null);
        selectedPosition = option.position();
        selectedGuess = option.title();
        finishRound(result.correct(), false, false, option.title());
    }

    private void submitAnswer(String guess) {
        if (answered || !answerOverlay.isVisible()) return;
        if (answerValidator == null) {
            finishRound(false, false, false, guess);
            return;
        }
        AnswerValidator.Result result = answerValidator.verify(null, guess);
        selectedPosition = null;
        selectedGuess = guess;
        finishRound(result.correct(), false, false, guess);
    }

    private void finishRound(boolean correct, boolean skipped, boolean timedOut, String guessText) {
        if (answered) return;
        answered = true;
        roundTimer.stop();
        roundLocked = true;
        if (answerValidator != null) {
            String title = answerValidator.correctAnswerTitle();
            revealedAnswerTitle = title == null ? "" : title;
        }
        // The picture stops floating once the round is answered.
        stopFloating();

        int points = correct ? pointsAvailable : 0;
        int exp = points / 10;
        int timeMs = (int) Math.min(Integer.MAX_VALUE,
                (System.nanoTime() - roundStartNanos) / 1_000_000L);
        boolean perfect = correct && points >= BASE_POINTS;

        lastResult = new GameRoundResult(
                config == null ? 0 : config.roundId(),
                config == null ? 1 : config.roundNumber(),
                config == null ? 0 : config.contentId(),
                revealedAnswerTitle,
                0,   // no scene id for a still picture
                1,   // scene number
                1,   // scenes viewed
                hintIndex,
                correct,
                skipped,
                points,
                exp,
                timeMs,
                guessText,
                mode,
                perfect,
                config == null ? 0L : config.cacheId(),
                selectedPosition);

        if (!correct && pointsAvailable > 0) animatePoints(pointsAvailable, 0);
        pointsAvailable = points;

        if (!answerOverlay.isVisible()) openAnswerOverlay();
        showFeedback(correct, skipped, timedOut, guessText, points);
        if (perfect) playPerfectAnimation();
        refreshButtons();
        updateHintButton();
    }

    private void showFeedback(boolean correct, boolean skipped, boolean timedOut,
                              String guessText, int points) {
        lblAnswerFeedback.getStyleClass().removeAll("feedback-good", "feedback-bad");
        if (correct) {
            String text = "Correct!  +" + String.format(Locale.US, "%,d", points) + " points";
            if (points >= BASE_POINTS) text += "   —   PERFECT ROUND!";
            lblAnswerFeedback.setText(text);
            lblAnswerFeedback.getStyleClass().add("feedback-good");
        } else if (timedOut) {
            lblAnswerFeedback.setText("Time's up!  The celebrity was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        } else if (skipped) {
            lblAnswerFeedback.setText("Skipped.  The celebrity was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        } else {
            lblAnswerFeedback.setText("Not quite.  The celebrity was \"" + revealedAnswerTitle + "\".");
            lblAnswerFeedback.getStyleClass().add("feedback-bad");
        }

        for (Node node : choiceGrid.getChildren()) {
            if (!(node instanceof Button button)) continue;
            button.setDisable(true);
            String buttonTitle = choiceButtonTitle(button);
            if (!revealedAnswerTitle.isBlank()
                    && normalize(buttonTitle).equals(normalize(revealedAnswerTitle))) {
                button.getStyleClass().add("choice-correct");
            } else if (selectedGuess != null && buttonTitle.equalsIgnoreCase(selectedGuess)
                    && guessText != null) {
                button.getStyleClass().add("choice-wrong");
            }
        }
        searchField.setDisable(true);
        submitSearchButton.setDisable(true);
        hideSuggestions();
        nextRoundButton.setVisible(true);
        nextRoundButton.setManaged(true);
        Platform.runLater(() -> {
            if (!disposed && nextRoundButton.isVisible() && nextRoundButton.getScene() != null) {
                nextRoundButton.requestFocus();
            }
        });
    }

    private void updateHintButton() {
        boolean exhausted = hints.isEmpty() || hintIndex >= hints.size();
        if (hints.isEmpty()) {
            hintButton.setText("No hints");
        } else if (exhausted) {
            hintButton.setText("Hints used");
        } else {
            hintButton.setText("Hint (-" + String.format(Locale.US, "%,d", HINT_COST) + ")");
        }
        hintButton.setDisable(exhausted || roundLocked || answered);
    }

    private static String choiceButtonTitle(Button button) {
        String text = button == null || button.getText() == null ? "" : button.getText();
        int newline = text.indexOf('\n');
        return newline >= 0 ? text.substring(0, newline) : text;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String text = value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (text.startsWith("the ")) text = text.substring(4);
        return text;
    }

    private void playPerfectAnimation() {
        lblPerfect.setVisible(true);
        lblPerfect.setOpacity(0);
        lblPerfect.setScaleX(0.55);
        lblPerfect.setScaleY(0.55);

        ScaleTransition scale = new ScaleTransition(Duration.millis(420), lblPerfect);
        scale.setToX(1);
        scale.setToY(1);
        scale.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition fade = new FadeTransition(Duration.millis(260), lblPerfect);
        fade.setToValue(1);
        new ParallelTransition(scale, fade).play();

        Platform.runLater(() -> Confetti.play(confettiLayer, 110));

        PauseTransition hide = new PauseTransition(Duration.seconds(3.4));
        hide.setOnFinished(e -> {
            FadeTransition out = new FadeTransition(Duration.millis(300), lblPerfect);
            out.setToValue(0);
            out.setOnFinished(x -> lblPerfect.setVisible(false));
            out.play();
        });
        hide.play();
    }

    private void refreshButtons() {
        chooseAnswerButton.setDisable(roundLocked || answered);
        skipTextButton.setDisable(roundLocked || answered);
        hintButton.setDisable(roundLocked || answered || hints.isEmpty() || hintIndex >= hints.size());
    }

    // ------------------------------------------------------------------
    //  Animations
    // ------------------------------------------------------------------
    private void playIntro() {
        slideFadeIn(topBar, -20, 0);
        slideFadeIn(clapperBar, -10, 120);
        slideFadeIn(mediaBorder, 24, 220);
        slideFadeIn(controlsBar, 18, 380);
        playClap();
    }

    /** Clapper snaps shut + a quick white flash. */
    private void playClap() {
        clapperStripes.setTranslateY(-30);
        Timeline clap = new Timeline(
                new KeyFrame(Duration.ZERO,        new KeyValue(clapperStripes.translateYProperty(), -30)),
                new KeyFrame(Duration.millis(140), new KeyValue(clapperStripes.translateYProperty(), 0, Interpolator.EASE_IN)),
                new KeyFrame(Duration.millis(200), new KeyValue(clapperStripes.translateYProperty(), 3)),
                new KeyFrame(Duration.millis(270), new KeyValue(clapperStripes.translateYProperty(), 0)),
                new KeyFrame(Duration.millis(140), new KeyValue(clapperFlash.opacityProperty(), 0.55)),
                new KeyFrame(Duration.millis(420), new KeyValue(clapperFlash.opacityProperty(), 0)));
        clap.play();
    }

    private void slideFadeIn(Node n, double fromY, double delayMs) {
        n.setOpacity(0);
        n.setTranslateY(fromY);
        FadeTransition f = new FadeTransition(Duration.millis(450), n);
        f.setToValue(1);
        TranslateTransition t = new TranslateTransition(Duration.millis(450), n);
        t.setToY(0);
        t.setInterpolator(Interpolator.EASE_OUT);
        ParallelTransition p = new ParallelTransition(f, t);
        p.setDelay(Duration.millis(delayMs));
        p.play();
    }

    private void popNode(Node n) {
        n.setScaleX(0.7); n.setScaleY(0.7); n.setOpacity(0);
        ScaleTransition s = new ScaleTransition(Duration.millis(260), n);
        s.setToX(1); s.setToY(1); s.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition f = new FadeTransition(Duration.millis(200), n);
        f.setToValue(1);
        new ParallelTransition(s, f).play();
    }

    private void swapText(Label l, String text) {
        FadeTransition out = new FadeTransition(Duration.millis(120), l);
        out.setToValue(0);
        out.setOnFinished(e -> { l.setText(text); popNode(l); });
        out.play();
    }

    private void pulse(Node n, double peak) {
        ScaleTransition s = new ScaleTransition(Duration.millis(140), n);
        s.setToX(peak); s.setToY(peak);
        s.setAutoReverse(true);
        s.setCycleCount(2);
        s.play();
    }

    private void shake(Node n) {
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO,        new KeyValue(n.translateXProperty(), 0)),
                new KeyFrame(Duration.millis(50),  new KeyValue(n.translateXProperty(), -8)),
                new KeyFrame(Duration.millis(100), new KeyValue(n.translateXProperty(), 8)),
                new KeyFrame(Duration.millis(150), new KeyValue(n.translateXProperty(), -5)),
                new KeyFrame(Duration.millis(200), new KeyValue(n.translateXProperty(), 5)),
                new KeyFrame(Duration.millis(250), new KeyValue(n.translateXProperty(), 0)));
        t.play();
    }

    private void fadeTo(Node n, double to, int ms, Runnable after) {
        FadeTransition f = new FadeTransition(Duration.millis(ms), n);
        f.setToValue(to);
        if (after != null) f.setOnFinished(e -> after.run());
        f.play();
    }

    private void showLoading(boolean show) {
        if (show) {
            loadingBox.setVisible(true);
            ringSpin.play();
            fadeTo(loadingBox, 1, 150, null);
        } else if (loadingBox.isVisible()) {
            fadeTo(loadingBox, 0, 250, () -> { loadingBox.setVisible(false); ringSpin.pause(); });
        }
    }

    private void showToast(String text) {
        if (toastAnim != null) toastAnim.stop();
        lblPenaltyToast.setText(text);
        lblPenaltyToast.setVisible(true);
        lblPenaltyToast.setOpacity(1);
        TranslateTransition tt = new TranslateTransition(Duration.millis(1200), lblPenaltyToast);
        tt.setFromY(24); tt.setToY(-8); tt.setInterpolator(Interpolator.EASE_OUT);
        FadeTransition ft = new FadeTransition(Duration.millis(800), lblPenaltyToast);
        ft.setFromValue(1); ft.setToValue(0); ft.setDelay(Duration.millis(400));
        toastAnim = new ParallelTransition(tt, ft);
        toastAnim.setOnFinished(e -> lblPenaltyToast.setVisible(false));
        toastAnim.play();
    }
}
