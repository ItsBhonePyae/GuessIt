package Controller;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Entry point for a complete movie match:
 * setup → rounds (MoviePlay) → result page → optional report.
 *
 * <p>The movie catalogue and every log row come from MySQL through
 * {@link GameDao}. FXML files live in {@code src/main/java/View}, so they are
 * loaded from the source tree (same convention as the asset dashboard).</p>
 */
public class MovieMatchApp extends Application {

    private static final int MAX_CHOICES = 4;

    private Stage stage;
    private Scene scene;
    private MoviePlay currentRound;

    private int userId;
    private long matchId;
    private long matchStartNanos;
    private int totalRounds;
    private int secondsPerRound;
    private String mode = GameDao.MODE_CHOICE;
    private List<GameDao.MovieInfo> pool = List.of();
    private List<String> choiceTitles = List.of();
    private int roundIndex;

    private final List<GameRoundResult> results = new ArrayList<>();
    private int totalScore;
    private int correctRounds;
    private int hintsUsed;
    private int currentStreak;
    private int bestStreak;
    private int totalExp;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        stage.setTitle("GuessIt — Movie Match");
        stage.setMinWidth(1000);
        stage.setMinHeight(720);
        showSetup();
    }

    // ------------------------------------------------------------------
    //  Screens
    // ------------------------------------------------------------------
    public void showSetup() {
        disposeRound();
        try {
            int available = GameDao.loadPlayableMovies("movie").size();
            FXMLLoader loader = new FXMLLoader(resolveView("Match_Setup.fxml").toUri().toURL());
            Parent root = loader.load();
            MatchSetupController controller = loader.getController();
            controller.init(this, available);
            showRoot(root);
        } catch (Exception e) {
            showError("Could not open the match setup", e);
        }
    }

    public void startMatch(int rounds, int seconds, String mode) {
        try {
            List<GameDao.MovieInfo> movies = new ArrayList<>(GameDao.loadPlayableMovies("movie"));
            if (movies.isEmpty()) {
                showError("No playable movies", new IllegalStateException(
                        "Add a movie with at least one scene in Asset Management first."));
                return;
            }
            int requested = Math.max(1, rounds);
            totalRounds = requested;
            pool = buildDeck(movies, requested);

            this.mode = GameDao.MODE_SEARCH.equals(mode) ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
            this.secondsPerRound = Math.max(10, seconds);
            userId = GameDao.currentUserId();
            choiceTitles = GameDao.loadChoiceTitles("movie", 14);
            matchId = GameDao.startMatch(userId, this.mode, totalRounds);
            matchStartNanos = System.nanoTime();

            roundIndex = 0;
            results.clear();
            totalScore = 0;
            correctRounds = 0;
            hintsUsed = 0;
            currentStreak = 0;
            bestStreak = 0;
            totalExp = 0;

            playRound();
        } catch (SQLException e) {
            showError("Could not start the match", e);
        }
    }

    /**
     * Fills the requested number of rounds. When there are enough distinct
     * movies this is just one shuffled deck (no duplicates). If the player
     * asks for more rounds, a fresh shuffled deck is appended so the same
     * movie is never played back-to-back.
     */
    private static List<GameDao.MovieInfo> buildDeck(List<GameDao.MovieInfo> movies, int rounds) {
        List<GameDao.MovieInfo> deck = new ArrayList<>();
        while (deck.size() < rounds) {
            List<GameDao.MovieInfo> batch = new ArrayList<>(movies);
            Collections.shuffle(batch);
            if (!deck.isEmpty() && batch.size() > 1
                    && batch.get(0).contentId() == deck.get(deck.size() - 1).contentId()) {
                Collections.swap(batch, 0, 1);
            }
            for (GameDao.MovieInfo movie : batch) {
                if (deck.size() >= rounds) break;
                deck.add(movie);
            }
        }
        return List.copyOf(deck);
    }

    private void playRound() {
        disposeRound();
        GameDao.MovieInfo movie = pool.get(roundIndex);
        try {
            long roundId = GameDao.startRound(matchId, roundIndex + 1, movie.contentId(),
                    movie.sceneAt(0).sceneId());

            List<MoviePlay.SceneEntry> scenes = new ArrayList<>();
            for (GameDao.SceneInfo scene : movie.scenes()) {
                scenes.add(new MoviePlay.SceneEntry(scene.sceneId(), resolveMedia(scene.filePath())));
            }

            List<String> suggestions = new ArrayList<>(choiceTitles);
            if (!suggestions.contains(movie.title())) suggestions.add(movie.title());
            Collections.sort(suggestions);

            MoviePlay.RoundConfig config = new MoviePlay.RoundConfig(
                    roundId,
                    roundIndex + 1,
                    totalRounds,
                    mode,
                    scenes,
                    movie.hints(),
                    pickChoices(movie.title()),
                    suggestions,
                    movie.title(),
                    movie.contentId(),
                    secondsPerRound,
                    currentStreak);

            FXMLLoader loader = new FXMLLoader(resolveView("MoviePlay.fxml").toUri().toURL());
            Parent root = loader.load();
            currentRound = loader.getController();
            currentRound.setListener(new MoviePlay.RoundListener() {
                @Override
                public void onLeave() {
                    abandonAndSetup();
                }

                @Override
                public void onRoundComplete(GameRoundResult result) {
                    completeRound(result);
                }
            });
            currentRound.startRound(config);
            showRoot(root);
        } catch (Exception e) {
            showError("Could not start round " + (roundIndex + 1), e);
        }
    }

    private void completeRound(GameRoundResult result) {
        try {
            GameDao.finishRound(result.roundId(), result.sceneId(), result.scenesViewed(),
                    result.hintsUsed(), result.correct(), result.skipped(), result.points(),
                    result.exp(), result.timeTakenMs());
            GameDao.saveGuess(result.roundId(), result.guessText(),
                    result.correct() ? result.contentId() : null, result.correct());
        } catch (SQLException e) {
            System.err.println("Could not save round " + result.roundNumber() + ": " + e.getMessage());
        }

        results.add(result);
        totalScore += result.points();
        totalExp += result.exp();
        hintsUsed += result.hintsUsed();

        if (result.correct()) {
            correctRounds++;
            currentStreak++;
            bestStreak = Math.max(bestStreak, currentStreak);
        } else {
            currentStreak = 0;
        }

        roundIndex++;
        if (roundIndex < totalRounds) {
            playRound();
        } else {
            showResult();
        }
    }

    private void showResult() {
        int durationSeconds = (int) ((System.nanoTime() - matchStartNanos) / 1_000_000_000L);

        try {
            GameDao.finishMatch(matchId, correctRounds, totalScore, totalExp, hintsUsed,
                    bestStreak, durationSeconds);
            GameDao.updateUserStats(userId, totalRounds, correctRounds, totalScore,
                    currentStreak, bestStreak, totalExp);
        } catch (SQLException e) {
            System.err.println("Could not finish the match: " + e.getMessage());
        }
        matchId = 0;
        disposeRound();

        try {
            FXMLLoader loader = new FXMLLoader(resolveView("Match_Result.fxml").toUri().toURL());
            Parent root = loader.load();
            MatchResultController controller = loader.getController();
            controller.init(this, results, totalRounds, totalScore, correctRounds, bestStreak,
                    hintsUsed, durationSeconds, userId);
            showRoot(root);
        } catch (Exception e) {
            showError("Could not open the result page", e);
        }
    }

    private void abandonAndSetup() {
        if (matchId > 0) {
            GameDao.abandonMatch(matchId);
            matchId = 0;
        }
        disposeRound();
        showSetup();
    }

    // ------------------------------------------------------------------
    //  Helpers
    // ------------------------------------------------------------------
    private List<String> pickChoices(String answer) {
        List<String> candidates = new ArrayList<>(choiceTitles);
        candidates.removeIf(title -> normalize(title).equals(normalize(answer)));
        Collections.shuffle(candidates);

        List<String> chosen = new ArrayList<>();
        for (String title : candidates) {
            if (chosen.size() >= MAX_CHOICES - 1) break;
            if (!chosen.contains(title)) chosen.add(title);
        }
        return chosen;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase().replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private void showRoot(Parent root) {
        if (scene == null) {
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            double scale = Math.max(1.0, Screen.getPrimary().getOutputScaleX());
            double width = Math.min(1280, Math.max(980, bounds.getWidth() / scale - 30));
            double height = Math.min(820, Math.max(720, bounds.getHeight() / scale - 50));
            scene = new Scene(root, width, height);
            stage.setScene(scene);
            stage.setX(bounds.getMinX() / scale);
            stage.setY(bounds.getMinY() / scale);
        } else {
            scene.setRoot(root);
        }
        if (!stage.isShowing()) stage.show();
    }

    private void disposeRound() {
        if (currentRound != null) {
            currentRound.dispose();
            currentRound = null;
        }
    }

    public void exit() {
        disposeRound();
        if (stage != null) stage.close();
    }

    private void showError(String title, Throwable error) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("GuessIt");
        alert.setHeaderText(title);
        alert.setContentText(error.getMessage());
        alert.showAndWait();
    }

    /** Resolves a clip path from the database to a real file. */
    static Path resolveMedia(String filePath) {
        if (filePath == null || filePath.isBlank()) return Path.of("");
        try {
            Path direct = Path.of(filePath);
            if (direct.isAbsolute() && Files.exists(direct)) return direct;
        } catch (Exception ignored) {
            // not a filesystem path, try the classpath
        }

        String resource = filePath.startsWith("/") ? filePath : "/" + filePath;
        var url = MovieMatchApp.class.getResource(resource);
        if (url != null) {
            try {
                return Path.of(url.toURI());
            } catch (Exception ignored) {
                // fall through
            }
        }

        Path source = Path.of("src/main/resources" + resource);
        if (Files.exists(source)) return source;
        return Path.of(filePath);
    }

    /** Finds an FXML view in {@code src/main/java/View}. */
    static Path resolveView(String fileName) {
        Path path = Path.of("src/main/java/View", fileName);
        if (Files.exists(path)) return path;
        path = Path.of(System.getProperty("user.dir"), "src/main/java/View", fileName);
        if (Files.exists(path)) return path;
        throw new IllegalStateException("Could not find View/" + fileName);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
