package MainApp.controller;

import MainApp.tmdb.PosterStore;
import MainApp.util.GCoin;
import MainApp.util.RewardClaimAnimation;
import MainApp.util.Skeleton;
import MainApp.util.PageLifecycle;
import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Result page: match summary and the round-by-round table with poster previews. */
public class ResultController implements PageLifecycle {

    private static final double POSTER_W = 68;
    private static final double POSTER_H = 102;

    @FXML private StackPane rootPane;
    @FXML private Label lblResultTitle;
    @FXML private Label lblTitleColumn;
    @FXML private Button btnPlayAgain;
    @FXML private VBox roundsBox;

    private GameHost host;
    private List<GameRoundResult> results = List.of();
    private int userId;
    private int matchScore;
    private int coinsEarned;
    private boolean coinRewardShown;
    private final Map<String, Image> posterCache = new HashMap<>();
    private final List<Skeleton.Shine> posterShines = new ArrayList<>();
    private final List<Animation> rowAnimations = new ArrayList<>();
    private boolean disposed;

    public void init(GameHost host, List<GameRoundResult> results, int totalRounds,
                     int score, int correct, int streak, int hints, int seconds,
                     int userId, int coinsEarned) {
        if (disposed) {
            return;
        }
        this.host = host;
        this.results = results == null ? List.of() : List.copyOf(results);
        this.userId = userId;
        this.matchScore = Math.max(0, score);
        this.coinsEarned = Math.max(0, coinsEarned);
        this.coinRewardShown = false;

        boolean song = host != null && "song".equals(host.contentType());
        boolean challenge = host != null && host.isDailyChallenge();
        if (lblResultTitle != null) {
            lblResultTitle.setText(challenge ? "Daily Challenge complete" : "Match complete");
        }
        boolean celebrity = host != null && "celebrity".equals(host.contentType());
        lblTitleColumn.setText(challenge ? "Content" : song ? "Song" : celebrity ? "Celebrity" : "Movie");
        if (btnPlayAgain != null) {
            btnPlayAgain.setVisible(!challenge);
            btnPlayAgain.setManaged(!challenge);
        }

        roundsBox.getChildren().clear();
        stopRowAnimations();
        int index = 0;
        for (GameRoundResult result : this.results) {
            GridPane row = roundRow(result);
            roundsBox.getChildren().add(row);
            animateRowIn(row, index++);
        }
    }

    @Override
    public void onPageShown() {
        if (disposed || coinRewardShown || coinsEarned <= 0 || rootPane == null) {
            return;
        }
        coinRewardShown = true;
        Platform.runLater(() -> {
            if (disposed || rootPane == null) {
                return;
            }
            String title = "+" + coinsEarned + (coinsEarned == 1
                    ? " G-coin Earned!" : " G-coins Earned!");
            String message = "From " + String.format(Locale.US, "%,d", matchScore)
                    + " points this match.";
            RewardClaimAnimation.play(rootPane, GCoin.image(), title, message, 150);
        });
    }

    @Override
    public void onPageHidden() {
        stopRowAnimations();
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        stopRowAnimations();
        disposed = true;
        if (roundsBox != null) {
            roundsBox.getChildren().clear();
        }
        posterCache.clear();
        for (Skeleton.Shine shine : posterShines) {
            shine.dispose();
        }
        posterShines.clear();
        results = List.of();
        host = null;
    }

    private void stopRowAnimations() {
        for (Animation animation : rowAnimations) {
            animation.stop();
        }
        rowAnimations.clear();
        if (roundsBox != null) {
            for (Node row : roundsBox.getChildren()) {
                row.setOpacity(1);
                row.setTranslateY(0);
            }
        }
    }

    private GridPane roundRow(GameRoundResult result) {
        GridPane row = new GridPane();
        row.getStyleClass().add("result-row");
        row.getColumnConstraints().addAll(
                percent(8), percent(46), percent(16), percent(15), percent(15));

        Label number = new Label(String.valueOf(result.roundNumber()));
        number.getStyleClass().add("result-number");

        String title = result.movieTitle() == null || result.movieTitle().isBlank()
                ? "Unknown" : result.movieTitle();
        StackPane poster = posterCard(posterFileOf(result), title);
        Label movie = new Label(title);
        movie.getStyleClass().add("result-movie");
        HBox movieCell = new HBox(14, poster, movie);
        movieCell.setAlignment(Pos.CENTER_LEFT);

        Label state = new Label(result.correct() ? "Correct"
                : result.skipped() ? "Skipped" : "Missed");
        state.getStyleClass().addAll("result-pill",
                result.correct() ? "result-pill-win" : "result-pill-loss");

        Label points = new Label(result.points() > 0
                ? "+" + String.format(Locale.US, "%,d", result.points()) : "0");
        points.getStyleClass().add("result-points");

        Label time = new Label(formatDuration(result.timeTakenMs()));
        time.getStyleClass().add("result-time");

        row.add(number, 0, 0);
        row.add(movieCell, 1, 0);
        row.add(state, 2, 0);
        row.add(points, 3, 0);
        row.add(time, 4, 0);
        return row;
    }

    /** Rows rise from the bottom one after another, like the history page. */
    private void animateRowIn(Node row, int index) {
        if (disposed) {
            row.setOpacity(1);
            row.setTranslateY(0);
            return;
        }
        Duration delay = Duration.millis(Math.min(index, 9) * 60.0);
        row.setOpacity(0);
        row.setTranslateY(40);

        FadeTransition fade = new FadeTransition(Duration.millis(240), row);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setDelay(delay);
        fade.setInterpolator(Interpolator.EASE_OUT);

        TranslateTransition rise = new TranslateTransition(Duration.millis(360), row);
        rise.setFromY(40);
        rise.setToY(0);
        rise.setDelay(delay);
        rise.setInterpolator(Interpolator.EASE_OUT);
        rise.setOnFinished(event -> {
            row.setTranslateY(0);
            row.setOpacity(1);
        });

        rowAnimations.add(fade);
        rowAnimations.add(rise);
        fade.play();
        rise.play();
    }

    private String posterFileOf(GameRoundResult result) {
        return host == null ? null : host.posterFileFor(result.contentId());
    }

    private StackPane posterCard(String posterFile, String title) {
        StackPane holder = new StackPane();
        holder.getStyleClass().add("result-poster");
        holder.setMinSize(POSTER_W, POSTER_H);
        holder.setPrefSize(POSTER_W, POSTER_H);
        holder.setMaxSize(POSTER_W, POSTER_H);
        Rectangle clip = new Rectangle(POSTER_W, POSTER_H);
        clip.setArcWidth(10);
        clip.setArcHeight(10);
        holder.setClip(clip);

        Image image = poster(posterFile);
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setFitWidth(POSTER_W);
            view.setFitHeight(POSTER_H);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            posterShines.add(Skeleton.attachImage(holder, view, image));
            holder.getStyleClass().add("result-poster-loading");
        } else {
            Label fallback = new Label(initials(title));
            fallback.getStyleClass().add("result-poster-letter");
            holder.getChildren().add(fallback);
            holder.getStyleClass().add("result-poster-empty");
        }
        Tooltip.install(holder, new Tooltip(title));
        return holder;
    }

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
                    POSTER_W * 2, POSTER_H * 2, true, true, true);
        }
        posterCache.put(posterFile, image);
        return image;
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

    private static String formatDuration(Integer millis) {
        if (millis == null || millis <= 0) {
            return "—";
        }
        int seconds = millis / 1000;
        return seconds >= 60
                ? (seconds / 60) + "m " + (seconds % 60) + "s"
                : seconds + "s";
    }

    private static ColumnConstraints percent(double width) {
        ColumnConstraints constraints = new ColumnConstraints();
        constraints.setPercentWidth(width);
        return constraints;
    }

    @FXML
    void onDone() {
        if (host != null) {
            host.done();
        }
    }

    @FXML
    void onPlayAgain() {
        if (host != null) {
            host.playAgain();
        }
    }

    @FXML
    void onReport() {
        if (results.isEmpty()) {
            return;
        }
        ReportDialog.show(results, userId, rootPane.getScene() == null
                ? null : rootPane.getScene().getWindow());
    }
}
