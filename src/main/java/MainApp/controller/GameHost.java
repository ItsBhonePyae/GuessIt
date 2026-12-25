package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.model.MatchConfig;
import MainApp.util.MediaPath;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.Session;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Orchestrates a match: setup → rounds → result. Ports MovieMatchApp's flow. */
public final class GameHost {

    private GameHost() {
    }

    private int roundIndex;
    private int totalRounds;
    private int secondsPerRound;
    private String mode = GameDao.MODE_CHOICE;
    // "movie" or "celebrity": picks the catalogue, the round screen and the lobby.
    private String contentType = "movie";
    private List<GameDao.MovieInfo> deck = new ArrayList<>();
    private List<String> choiceTitles = new ArrayList<>();
    private final List<GameRoundResult> results = new ArrayList<>();
    private long matchId;
    private int userId;
    private long startedAt;
    private int totalScore;
    private int totalExp;
    private int correctRounds;
    private int hintsUsed;
    private int streak;
    private int bestStreak;
    private MoviePlay currentRound;
    private CelebrityPlay currentCelebrityRound;

    public static void openSetup() {
        openSetup("movie");
    }

    /** Opens the same setup dialog for the movie or the celebrity catalogue. */
    public static void openSetup(String contentType) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/GameSetup.fxml"));
            Parent root = loader.load();
            GameSetupController controller = loader.getController();
            GameHost host = new GameHost();
            host.contentType = contentType;
            int available = host.isCelebrity()
                    ? GameDao.loadPlayableCelebrities().size()
                    : GameDao.loadPlayableMovies("movie").size();
            controller.init(host, available, contentType);

            Stage stage = new Stage(StageStyle.TRANSPARENT);
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(Navigator.stage());
            stage.setTitle("Game settings");
            Scene scene = new Scene(root, 680, 560, Color.TRANSPARENT);
            MainApp.util.Theme.apply(scene);
            Stage owner = Navigator.stage();
            String setupCss = GameHost.class.getResource("/fxml/MainApp/MoviePlay.css").toExternalForm();
            if (!scene.getStylesheets().contains(setupCss)) {
                scene.getStylesheets().add(setupCss);
            }
            ModalPositioning.configureModal(stage, scene, owner);
            controller.setStage(stage);
            stage.show();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open game setup", e);
        }
    }

    boolean isCelebrity() {
        return "celebrity".equals(contentType);
    }

    public void startMatch(int rounds, int seconds, String selectedMode) {
        try {
            List<GameDao.MovieInfo> items = isCelebrity()
                    ? GameDao.loadPlayableCelebrities()
                    : GameDao.loadPlayableMovies("movie");
            if (items.isEmpty()) {
                return;
            }
            totalRounds = Math.max(1, rounds);
            secondsPerRound = Math.max(10, seconds);
            mode = GameDao.MODE_SEARCH.equals(selectedMode)
                    ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
            deck = buildDeck(items, totalRounds);
            choiceTitles = GameDao.loadChoiceTitles(contentType, 14);
            userId = Session.userId() > 0 ? Session.userId() : GameDao.currentUserId();
            matchId = GameDao.startMatch(userId, mode, totalRounds, contentType);
            results.clear();
            roundIndex = 0;
            totalScore = 0;
            totalExp = 0;
            correctRounds = 0;
            hintsUsed = 0;
            streak = 0;
            bestStreak = 0;
            startedAt = System.nanoTime();
            playRound();
        } catch (Exception e) {
            throw new IllegalStateException("Could not start match", e);
        }
    }

    static List<GameDao.MovieInfo> buildDeck(List<GameDao.MovieInfo> movies, int rounds) {
        List<GameDao.MovieInfo> deck = new ArrayList<>();
        List<GameDao.MovieInfo> batch = new ArrayList<>(movies);
        if (batch.isEmpty() || rounds <= 0) {
            return deck;
        }
        while (deck.size() < rounds) {
            Collections.shuffle(batch);
            if (!deck.isEmpty() && batch.size() > 1
                    && deck.get(deck.size() - 1).contentId() == batch.get(0).contentId()) {
                Collections.swap(batch, 0, 1);
            }
            for (GameDao.MovieInfo movie : batch) {
                deck.add(movie);
                if (deck.size() == rounds) {
                    break;
                }
            }
        }
        return deck;
    }

    private void playRound() {
        disposeRound();
        GameDao.MovieInfo item = deck.get(roundIndex);
        try {
            int sceneId = item.hasScenes() ? item.sceneAt(0).sceneId() : 0;
            long roundId = GameDao.startRound(matchId, roundIndex + 1,
                    item.contentId(), sceneId);
            if (isCelebrity()) {
                playCelebrityRound(item, roundId);
            } else {
                playMovieRound(item, roundId);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not start round", e);
        }
    }

    private void playMovieRound(GameDao.MovieInfo movie, long roundId) throws Exception {
        List<MoviePlay.SceneEntry> scenes = new ArrayList<>();
        for (GameDao.SceneInfo scene : movie.scenes()) {
            scenes.add(new MoviePlay.SceneEntry(
                    scene.sceneId(), MediaPath.resolve(scene.filePath())));
        }
        List<String> suggestions = new ArrayList<>(choiceTitles);
        suggestions.add(movie.title());
        Collections.sort(suggestions);

        FXMLLoader loader = new FXMLLoader(
                GameHost.class.getResource("/fxml/MainApp/Play.fxml"));
        Parent root = loader.load();
        MoviePlay play = loader.getController();
        play.setListener(new MoviePlay.RoundListener() {
            @Override
            public void onLeave() {
                abandon();
            }

            @Override
            public void onRoundComplete(GameRoundResult result) {
                completeRound(result);
            }
        });
        play.startRound(new MoviePlay.RoundConfig(roundId, roundIndex + 1, totalRounds,
                mode, scenes, movie.hints(), pickChoices(movie.title()),
                suggestions, movie.title(), movie.contentId(), secondsPerRound, streak));
        currentRound = play;
        Navigator.show(root, "play");
    }

    /** Celebrity round: the photo from content.poster_file replaces the video. */
    private void playCelebrityRound(GameDao.MovieInfo celebrity, long roundId) throws Exception {
        List<String> suggestions = new ArrayList<>(choiceTitles);
        suggestions.add(celebrity.title());
        Collections.sort(suggestions);

        FXMLLoader loader = new FXMLLoader(
                GameHost.class.getResource("/fxml/MainApp/PlayCelebrity.fxml"));
        Parent root = loader.load();
        CelebrityPlay play = loader.getController();
        play.setListener(new CelebrityPlay.RoundListener() {
            @Override
            public void onLeave() {
                abandon();
            }

            @Override
            public void onRoundComplete(GameRoundResult result) {
                completeRound(result);
            }
        });
        // Same picture the lobby/admin downloaded from TMDB.
        javafx.scene.image.Image photo =
                MainApp.tmdb.PosterStore.load(celebrity.posterFile(), 900);
        play.setGuessImage(photo);
        play.startRound(new CelebrityPlay.RoundConfig(roundId, roundIndex + 1, totalRounds,
                mode, celebrity.hints(), pickChoices(celebrity.title()),
                suggestions, celebrity.title(), celebrity.contentId(),
                secondsPerRound, streak));
        currentCelebrityRound = play;
        Navigator.show(root, "play");
    }

    private List<String> pickChoices(String answer) {
        List<String> choices = new ArrayList<>();
        String normalized = normalize(answer);
        for (String title : choiceTitles) {
            if (!normalize(title).equals(normalized)) {
                choices.add(title);
            }
        }
        Collections.shuffle(choices);
        return new ArrayList<>(choices.subList(0, Math.min(3, choices.size())));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase()
                .replaceAll("[^a-z0-9 ]", "").replaceAll("\\s+", " ").trim()
                .replaceFirst("^the ", "");
    }

    private void completeRound(GameRoundResult result) {
        try {
            GameDao.finishRound(result.roundId(), result.sceneId(), result.scenesViewed(),
                    result.hintsUsed(), result.correct(), result.skipped(),
                    result.points(), result.exp(), result.timeTakenMs());
            GameDao.saveGuess(result.roundId(), result.guessText(),
                    result.correct() ? result.contentId() : null, result.correct());
        } catch (Exception ignored) {
            // A failed log must never stop the match.
        }
        results.add(result);
        totalScore += result.points();
        totalExp += result.exp();
        hintsUsed += result.hintsUsed();
        if (result.correct()) {
            streak++;
            correctRounds++;
            bestStreak = Math.max(bestStreak, streak);
        } else {
            streak = 0;
        }
        roundIndex++;
        if (roundIndex < totalRounds) {
            playRound();
        } else {
            showResult();
        }
    }

    private void showResult() {
        int seconds = (int) ((System.nanoTime() - startedAt) / 1_000_000_000L);
        try {
            GameDao.finishMatch(matchId, correctRounds, totalScore, totalExp,
                    hintsUsed, bestStreak, seconds);
            GameDao.updateUserStats(userId, totalRounds, correctRounds, totalScore,
                    streak, bestStreak, totalExp);
        } catch (Exception ignored) {
            // Best effort.
        }
        disposeRound();
        matchId = 0;
        try {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/Result.fxml"));
            Parent root = loader.load();
            ResultController controller = loader.getController();
            controller.init(this, results, totalRounds, totalScore, correctRounds,
                    bestStreak, hintsUsed, seconds, userId);
            Navigator.show(root, "result");
        } catch (IOException e) {
            throw new IllegalStateException("Could not open results", e);
        }
    }

    public void playAgain() {
        openSetup();
    }

    public void exitSetup() {
        Navigator.clear(lobbyKey());
        Navigator.go(lobbyKey());
    }

    public void done() {
        Navigator.clear("movie");
        Navigator.clear("play");
        Navigator.clear("result");
        Navigator.go("menu");
    }

    private void abandon() {
        if (matchId != 0) {
            try {
                GameDao.abandonMatch(matchId);
            } catch (Exception ignored) {
                // Best effort.
            }
        }
        matchId = 0;
        disposeRound();
        Navigator.clear("play");
        Navigator.clear("movie");
        Navigator.clear("celebrity");
        Navigator.go(lobbyKey());
    }

    /** The lobby page this match belongs to. */
    private String lobbyKey() {
        return isCelebrity() ? "celebrity" : "movie";
    }

    private void disposeRound() {
        if (currentRound != null) {
            currentRound.dispose();
            currentRound = null;
        }
        if (currentCelebrityRound != null) {
            currentCelebrityRound.dispose();
            currentCelebrityRound = null;
        }
    }
}
