package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.model.Question;
import MainApp.model.QuestionOption;
import MainApp.service.QuestionService;
import MainApp.tmdb.PosterStore;
import MainApp.util.MediaPath;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import atlantafx.base.controls.Popover;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Guided "how to play" tour: the real movie play page with a random movie and
 * a popover on each button explaining what it does and what it costs.
 *
 * <p>The demo round runs without a {@link GameHost}, so nothing is written to
 * the database and tutorial plays never appear in the match history.</p>
 */
final class HowToPlay {

    private record Step(String title, String body, String target) {
    }

    private static final List<Step> MOVIE_STEPS = List.of(
            new Step("The clip",
                    "This is the movie scene for the round. Click the big button to "
                            + "pause or replay it. The first 3 seconds of every clip are free.",
                    "#playButton"),
            new Step("More Timeline  (-1,000 then -1,500)",
                    "Reveals more footage of the same scene. The next slice costs "
                            + "1,000 points, and unlocking the full clip costs another 1,500.",
                    "#moreTimelineButton"),
            new Step("Change Scene  (-1,500)",
                    "Shows a different scene from the same movie for 1,500 points. "
                            + "The timeline restarts at 3 seconds on the new scene.",
                    "#changeSceneButton"),
            new Step("Hint  (-5 G-Coin)",
                    "Each hint costs 5 G-Coins from your wallet and describes the movie a "
                            + "little better. They get more specific as you use them.",
                    "#hintButton"),
            new Step("Choose Answer",
                    "Type the title or pick one of the choices. A correct answer keeps "
                            + "up to 10,000 points - every extra scene or timeline slice "
                            + "you used is already deducted.",
                    "#chooseAnswerButton"),
            new Step("Skip",
                    "Ends the round with 0 points. Better than letting the timer run out "
                            + "if you have no idea.",
                    "#skipTextButton"),
            new Step("The timer",
                    "Each round lasts 60 seconds by default. At 0:00 the round ends and "
                            + "you score nothing, so answer before it runs out.",
                    "#lblTimer"),
            new Step("Leave",
                    "Leaves the match whenever you want. Only real matches are stored in "
                            + "History - this tour is not saved anywhere.",
                    "#leaveButton"));

    /** Only targets that exist in PlayCelebrity.fxml - no video or timeline. */
    private static final List<Step> CELEBRITY_STEPS = List.of(
            new Step("The photo",
                    "This is the celebrity for the round. The picture is the only clue - "
                            + "look at the face before you answer.",
                    "#guessImage"),
            new Step("Hint  (-1,500)",
                    "If hints are available for the celebrity, each one costs 1,500 points "
                            + "and reveals a clue. With no hints the button reads \"No hints\".",
                    "#hintButton"),
            new Step("Choose Answer",
                    "Type the name or pick one of the choices. A correct answer keeps "
                            + "up to 10,000 points - every hint you used is already deducted.",
                    "#chooseAnswerButton"),
            new Step("Skip",
                    "Ends the round with 0 points. Better than letting the timer run out "
                            + "if you have no idea.",
                    "#skipTextButton"),
            new Step("The timer",
                    "Each round lasts 60 seconds by default. At 0:00 the round ends and "
                            + "you score nothing, so answer before it runs out.",
                    "#lblTimer"),
            new Step("Leave",
                    "Leaves the match whenever you want. Only real matches are stored in "
                            + "History - this tour is not saved anywhere.",
                    "#leaveButton"));

    private final Parent root;
    private final Runnable pauseRound;
    private final Runnable disposeRound;
    private final String contentType;
    private final String lobbyKey;
    private final List<Step> steps;
    private final Popover popover = new Popover();
    private final VBox content = new VBox(10);
    private final Label stepLabel = new Label();
    private final Label titleLabel = new Label();
    private final Label bodyLabel = new Label();
    private final Button nextButton = new Button("Next");
    private final Button backButton = new Button("Back");
    private final Button skipButton = new Button("Skip tour");

    private Node highlighted;
    private Node blurred;
    private StackPane finalOverlay;
    private int index;

    private HowToPlay(Parent root, Runnable pauseRound, Runnable disposeRound,
                      String contentType, List<Step> steps, String returnPage) {
        this.root = root;
        this.pauseRound = pauseRound;
        this.disposeRound = disposeRound;
        this.contentType = contentType;
        this.lobbyKey = returnPage == null || returnPage.isBlank() ? contentType : returnPage;
        this.steps = steps;
    }

    /** Opens the tour on a random playable movie. */
    static void start() {
        start("movie");
    }

    /**
     * Opens the tour returning to {@code returnPage} when it closes. The song
     * lobby shares the same guided tour until its own play screen exists.
     */
    static void start(String returnPage) {
        if ("celebrity".equalsIgnoreCase(returnPage)) {
            startCelebrity();
        } else {
            startMovie(returnPage);
        }
    }

    private static void startMovie(String returnPage) {
        Navigator.showFlowerLoader("Preparing the tutorial…");
        Thread worker = new Thread(() -> {
            List<GameDao.MovieInfo> movies;
            try {
                movies = GameDao.loadPlayableMovies("movie");
            } catch (Exception e) {
                movies = List.of();
            }
            if (movies.isEmpty()) {
                Platform.runLater(() -> {
                    Navigator.hideFlowerLoader();
                    showInfoAlert("No playable movies yet - add scenes in the admin console first.");
                });
                return;
            }

            List<GameDao.MovieInfo> shuffled = new ArrayList<>(movies);
            Collections.shuffle(shuffled);
            GameDao.MovieInfo movie = null;
            Question question = null;
            for (GameDao.MovieInfo candidate : shuffled) {
                Question stored = QuestionService.findStoredForContent(candidate.contentId());
                if (stored != null) {
                    QuestionService.PlayableQuestion played =
                            QuestionService.presentForPlay(stored);
                    if (played != null) {
                        movie = candidate;
                        question = played.question();
                        break;
                    }
                }
            }
            if (question == null || movie == null) {
                Platform.runLater(() -> {
                    Navigator.hideFlowerLoader();
                    showInfoAlert("No multiple-choice question is ready yet. Please try again in a moment.");
                });
                return;
            }
            List<MoviePlay.SceneEntry> scenes = new ArrayList<>();
            for (GameDao.SceneInfo scene : movie.scenes()) {
                scenes.add(new MoviePlay.SceneEntry(scene.sceneId(), MediaPath.resolve(scene.filePath())));
            }
            final GameDao.MovieInfo chosenMovie = movie;
            final Question chosenQuestion = question;
            final List<MoviePlay.SceneEntry> chosenScenes = scenes;
            Platform.runLater(() -> showMovieTour(chosenMovie, chosenScenes,
                    chosenQuestion, returnPage));
        }, "guessit-tutorial-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    private static void showMovieTour(GameDao.MovieInfo movie,
                                      List<MoviePlay.SceneEntry> scenes,
                                      Question question, String returnPage) {
        try {
            List<QuestionOption> options = question.options();
            AnswerValidator validator = tutorialValidator(question, movie.title());
            FXMLLoader loader = new FXMLLoader(
                    HowToPlay.class.getResource("/fxml/MainApp/Play.fxml"));
            Parent root = loader.load();
            MoviePlay play = loader.getController();
            HowToPlay tour = new HowToPlay(root, play::pauseVideo, play::dispose,
                    "movie", MOVIE_STEPS, returnPage);

            play.setListener(new MoviePlay.RoundListener() {
                @Override
                public void onLeave() {
                    tour.exit();
                }
            });
            play.setTutorialTimer(true);
            // roundId 0: this demo never touches the database.
            play.startRound(new MoviePlay.RoundConfig(0, 1, 1, GameDao.MODE_CHOICE,
                    scenes, movie.hints(), options, List.of(),
                    movie.contentId(), 0L, 60, 0, "movie", movie.posterFile(), validator));
            // The tour is about the buttons, not the 3-2-1 intro.
            play.skipCountdown();

            Navigator.hideFlowerLoader();
            Navigator.show(root, "tutorial", play);
            tour.mount();
        } catch (Exception e) {
            Navigator.hideFlowerLoader();
            showInfoAlert("Could not open the how-to-play tour. Please try again.");
        }
    }

    private static void startCelebrity() {
        Navigator.showFlowerLoader("Preparing the tutorial…");
        Thread worker = new Thread(() -> {
            List<GameDao.MovieInfo> celebrities;
            try {
                celebrities = GameDao.loadPlayableMovies("celebrity");
            } catch (Exception e) {
                celebrities = List.of();
            }
            if (celebrities.isEmpty()) {
                Platform.runLater(() -> {
                    Navigator.hideFlowerLoader();
                    showInfoAlert("No playable celebrities yet - add celebrity content first.");
                });
                return;
            }

            List<GameDao.MovieInfo> shuffled = new ArrayList<>(celebrities);
            Collections.shuffle(shuffled);
            GameDao.MovieInfo celebrity = null;
            Question question = null;
            for (GameDao.MovieInfo candidate : shuffled) {
                Question stored = QuestionService.findStoredForContent(candidate.contentId());
                if (stored != null) {
                    QuestionService.PlayableQuestion played =
                            QuestionService.presentForPlay(stored);
                    if (played != null) {
                        celebrity = candidate;
                        question = played.question();
                        break;
                    }
                }
            }
            if (question == null || celebrity == null) {
                Platform.runLater(() -> {
                    Navigator.hideFlowerLoader();
                    showInfoAlert("No multiple-choice question is ready yet. Please try again in a moment.");
                });
                return;
            }
            final GameDao.MovieInfo chosenCelebrity = celebrity;
            final Question chosenQuestion = question;
            Platform.runLater(() -> showCelebrityTour(chosenCelebrity, chosenQuestion));
        }, "guessit-tutorial-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    private static void showCelebrityTour(GameDao.MovieInfo celebrity, Question question) {
        try {
            List<QuestionOption> options = question.options();
            AnswerValidator validator = tutorialValidator(question, celebrity.title());
            FXMLLoader loader = new FXMLLoader(
                    HowToPlay.class.getResource("/fxml/MainApp/PlayCelebrity.fxml"));
            Parent root = loader.load();
            CelebrityPlay play = loader.getController();
            // No video in celebrity rounds: let the timer keep ticking during the tour.
            HowToPlay tour = new HowToPlay(root, () -> { }, play::dispose,
                    "celebrity", CELEBRITY_STEPS, "celebrity");

            play.setListener(new CelebrityPlay.RoundListener() {
                @Override
                public void onLeave() {
                    tour.exit();
                }
            });
            play.setGuessImage(PosterStore.load(celebrity.posterFile(), 900));
            play.setTutorialTimer(true);
            // roundId 0: this demo never touches the database.
            play.startRound(new CelebrityPlay.RoundConfig(0, 1, 1, GameDao.MODE_CHOICE,
                    celebrity.hints(), options, List.of(),
                    celebrity.contentId(), 0L, 60, 0, validator));
            play.skipCountdown();

            Navigator.hideFlowerLoader();
            Navigator.show(root, "tutorial", play);
            tour.mount();
        } catch (Exception e) {
            Navigator.hideFlowerLoader();
            showInfoAlert("Could not open the celebrity how-to-play tour. Please try again.");
        }
    }

    private static void showInfoAlert(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
        alert.showAndWait();
    }

    private static AnswerValidator tutorialValidator(Question question, String fallbackTitle) {
        String correctTitle = fallbackTitle == null ? "" : fallbackTitle;
        if (question != null) {
            for (QuestionOption option : question.options()) {
                if (option.position() == question.correctPosition()
                        && option.title() != null && !option.title().isBlank()) {
                    correctTitle = option.title();
                }
            }
        }
        final String answerTitle = correctTitle;
        return new AnswerValidator() {
            @Override
            public Result verify(Integer selectedPosition, String typedGuess) {
                boolean correct = selectedPosition != null
                        ? question != null && question.isCorrectPosition(selectedPosition)
                        : typedGuess != null
                        && normalize(typedGuess).equals(normalize(answerTitle));
                return new Result(correct, answerTitle);
            }

            @Override
            public String correctAnswerTitle() {
                return answerTitle;
            }
        };
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim()
                .replaceFirst("^the ", "");
    }

    private void mount() {
        buildContent();

        popover.setContentNode(content);
        popover.getStyleClass().add("tutorial-popover");
        popover.setHeaderAlwaysVisible(false);
        popover.setCloseButtonEnabled(false);
        popover.setDetachable(false);
        popover.setAutoHide(false);
        popover.setHideOnEscape(false);
        popover.setCornerRadius(12);
        popover.setArrowSize(10);
        popover.setArrowIndent(8);
        // An animated hide completes later and would close the next step's
        // popover, so steps switch instantly.
        popover.setAnimated(false);
        // The popover lives in its own window: carry the page's styles over.
        popover.getRoot().getStylesheets().setAll(root.getStylesheets());
        // PopoverSkin draws its bubble with a Path (default black fill/stroke),
        // so give the popup the active palette tokens and theme class too.
        MainApp.util.PlayerTheme.apply(popover.getRoot());

        showStep(0);
    }

    private void buildContent() {
        content.getStyleClass().add("tutorial-card");

        stepLabel.getStyleClass().add("tutorial-step");
        titleLabel.getStyleClass().add("tutorial-title");
        bodyLabel.getStyleClass().add("tutorial-body");
        bodyLabel.setWrapText(true);
        bodyLabel.setMaxWidth(340);

        nextButton.getStyleClass().add("tutorial-next");
        nextButton.setOnAction(event -> next());
        backButton.getStyleClass().add("tutorial-back");
        backButton.setOnAction(event -> showStep(index - 1));
        skipButton.getStyleClass().add("tutorial-skip");
        skipButton.setOnAction(event -> finish());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(10, skipButton, spacer, backButton, nextButton);
        actions.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        content.getChildren().setAll(stepLabel, titleLabel, bodyLabel, actions);
    }

    private void showStep(int step) {
        index = Math.max(0, Math.min(step, steps.size() - 1));
        Step current = steps.get(index);
        stepLabel.setText("STEP " + (index + 1) + " OF " + steps.size());
        titleLabel.setText(current.title());
        bodyLabel.setText(current.body());
        backButton.setDisable(index == 0);
        nextButton.setText(index == steps.size() - 1 ? "Finish" : "Next");

        highlight(current.target());
        Node target = root.lookup(current.target());
        if (target == null) {
            return;
        }
        popover.hide();
        popover.setArrowLocation(arrowFor(target));
        if (target.getBoundsInLocal().getWidth() > 0) {
            popover.show(target);
        } else {
            // First step: the page has not been laid out yet.
            Platform.runLater(() -> popover.show(target));
        }
    }

    /** Popover above targets in the lower half, below targets in the upper half. */
    private static Popover.ArrowLocation arrowFor(Node target) {
        Bounds bounds = target.localToScene(target.getBoundsInLocal());
        double sceneHeight = target.getScene() == null ? 800 : target.getScene().getHeight();
        return bounds.getCenterY() > sceneHeight / 2
                ? Popover.ArrowLocation.BOTTOM_CENTER
                : Popover.ArrowLocation.TOP_CENTER;
    }

    private void highlight(String targetId) {
        if (highlighted != null) {
            highlighted.getStyleClass().remove("tutorial-target");
            highlighted = null;
        }
        highlighted = root.lookup(targetId);
        if (highlighted != null) {
            highlighted.getStyleClass().add("tutorial-target");
        }
    }

    private void next() {
        // Do not let the round keep running while the tour moves on.
        pauseRound.run();
        if (index >= steps.size() - 1) {
            finish();
        } else {
            showStep(index + 1);
        }
    }

    /** Last step: centred prompt over the blurred page, asking to play for real. */
    private void finish() {
        if (highlighted != null) {
            highlighted.getStyleClass().remove("tutorial-target");
            highlighted = null;
        }
        popover.hide();

        if (!(root instanceof StackPane stack) || finalOverlay != null) {
            return;
        }
        if (!stack.getChildren().isEmpty()) {
            blurred = stack.getChildren().get(0);
            blurred.setEffect(new GaussianBlur(16));
        }

        Label ready = new Label("READY?");
        ready.getStyleClass().add("tutorial-step");
        Label question = new Label("Jump straight into a match?");
        question.getStyleClass().add("tutorial-title");
        Label text = new Label("You have seen every button - start a real match now, "
                + "or go back to the lobby.");
        text.getStyleClass().add("tutorial-body");
        text.setWrapText(true);
        text.setPrefWidth(280);
        text.setMaxWidth(280);

        Button start = new Button("Start a match");
        start.getStyleClass().add("tutorial-next");
        start.setOnAction(event -> startMatch());
        Button later = new Button("Not now");
        later.getStyleClass().add("tutorial-back");
        later.setOnAction(event -> exit());

        HBox actions = new HBox(10, later, start);
        actions.setAlignment(Pos.CENTER);

        VBox card = new VBox(10, ready, question, text, actions);
        card.getStyleClass().add("tutorial-final-card");
        card.setMaxWidth(Region.USE_PREF_SIZE);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        card.setAlignment(Pos.CENTER);
        for (Label label : new Label[]{ready, question, text}) {
            label.setMaxWidth(Double.MAX_VALUE);
            label.setAlignment(Pos.CENTER);
            label.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        }

        Region scrim = new Region();
        scrim.getStyleClass().add("tutorial-final-scrim");

        finalOverlay = new StackPane(scrim, card);
        finalOverlay.getStyleClass().add("tutorial-final");
        StackPane.setAlignment(card, Pos.CENTER);
        stack.getChildren().add(finalOverlay);
    }

    private void startMatch() {
        cleanup();
        if ("movie".equals(lobbyKey)) {
            GameHost.openSetup("movie");
        } else if ("celebrity".equals(lobbyKey)) {
            GameHost.openSetup("celebrity");
        }
    }

    private void exit() {
        cleanup();
    }

    private void cleanup() {
        if (highlighted != null) {
            highlighted.getStyleClass().remove("tutorial-target");
            highlighted = null;
        }
        popover.hide();
        if (blurred != null) {
            blurred.setEffect(null);
            blurred = null;
        }
        if (finalOverlay != null && finalOverlay.getParent() instanceof StackPane stack) {
            stack.getChildren().remove(finalOverlay);
            finalOverlay = null;
        }
        disposeRound.run();
        Navigator.clear("tutorial");
        Navigator.go(lobbyKey);
    }
}
