package MainApp.controller;

import MainApp.dao.GameDao;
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
import java.util.Random;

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

    private static final List<Step> STEPS = List.of(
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
            new Step("Hint  (-1,500)",
                    "Each hint costs 1,500 points and describes the movie a little better. "
                            + "They get more specific as you use them.",
                    "#hintButton"),
            new Step("Choose Answer",
                    "Type the title or pick one of the choices. A correct answer keeps "
                            + "up to 10,000 points - every hint, extra scene or timeline slice "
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

    private final Parent root;
    private final MoviePlay play;
    private final String returnPage;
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

    private HowToPlay(Parent root, MoviePlay play, String returnPage) {
        this.root = root;
        this.play = play;
        this.returnPage = returnPage == null || returnPage.isBlank() ? "movie" : returnPage;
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
        List<GameDao.MovieInfo> movies;
        try {
            movies = GameDao.loadPlayableMovies("movie");
        } catch (Exception e) {
            movies = List.of();
        }
        if (movies.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.INFORMATION,
                    "No playable movies yet - add scenes in the admin console first.");
            alert.setHeaderText(null);
            ModalPositioning.configureDialog(alert, ModalPositioning.focusedOwner());
            alert.showAndWait();
            return;
        }

        GameDao.MovieInfo movie = movies.get(new Random().nextInt(movies.size()));
        List<MoviePlay.SceneEntry> scenes = new ArrayList<>();
        for (GameDao.SceneInfo scene : movie.scenes()) {
            scenes.add(new MoviePlay.SceneEntry(scene.sceneId(), MediaPath.resolve(scene.filePath())));
        }

        List<String> titles;
        try {
            titles = new ArrayList<>(GameDao.loadChoiceTitles("movie", 20));
        } catch (Exception e) {
            titles = new ArrayList<>();
        }
        titles.removeIf(title -> title.equalsIgnoreCase(movie.title()));
        Collections.shuffle(titles);
        List<String> wrong = new ArrayList<>(titles.subList(0, Math.min(3, titles.size())));
        List<String> suggestions = new ArrayList<>(titles);
        suggestions.add(movie.title());
        Collections.sort(suggestions);

        try {
            FXMLLoader loader = new FXMLLoader(
                    HowToPlay.class.getResource("/fxml/MainApp/Play.fxml"));
            Parent root = loader.load();
            MoviePlay play = loader.getController();
            HowToPlay tour = new HowToPlay(root, play, returnPage);

            play.setListener(new MoviePlay.RoundListener() {
                @Override
                public void onLeave() {
                    tour.exit();
                }
            });
            // roundId 0: this demo never touches the database.
            play.startRound(new MoviePlay.RoundConfig(0, 1, 1, GameDao.MODE_CHOICE,
                    scenes, movie.hints(), wrong, suggestions, movie.title(),
                    movie.contentId(), 300, 0, "movie", movie.posterFile()));
            // The tour is about the buttons, not the 3-2-1 intro.
            play.skipCountdown();

            Navigator.show(root, "tutorial", play);
            tour.mount();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open the how-to-play tour", e);
        }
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
        index = Math.max(0, Math.min(step, STEPS.size() - 1));
        Step current = STEPS.get(index);
        stepLabel.setText("STEP " + (index + 1) + " OF " + STEPS.size());
        titleLabel.setText(current.title());
        bodyLabel.setText(current.body());
        backButton.setDisable(index == 0);
        nextButton.setText(index == STEPS.size() - 1 ? "Finish" : "Next");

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
        // Do not let the clip keep running while the tour moves on.
        play.pauseVideo();
        if (index >= STEPS.size() - 1) {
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
        if ("movie".equals(returnPage)) {
            GameHost.openSetup();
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
        play.dispose();
        Navigator.clear("tutorial");
        Navigator.go(returnPage);
    }
}
