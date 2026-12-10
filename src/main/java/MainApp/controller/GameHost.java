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
import javafx.scene.effect.Effect;
import javafx.scene.effect.GaussianBlur;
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

    public static void openSetup() {
        try {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/GameSetup.fxml"));
            Parent root = loader.load();
            GameSetupController controller = loader.getController();
            GameHost host = new GameHost();
            controller.init(host, GameDao.loadPlayableMovies("movie").size());

            Stage stage = new Stage();
            stage.initStyle(StageStyle.TRANSPARENT);
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(Navigator.stage());
            stage.setTitle("Game settings");
            Scene scene = new Scene(root, 680, 560, Color.TRANSPARENT);
            MainApp.util.Theme.apply(scene);
            root.setStyle("-fx-background-color: transparent;");

            Stage owner = Navigator.stage();
            Parent ownerRoot = owner == null || owner.getScene() == null
                    ? null : owner.getScene().getRoot();
            Effect previousEffect = ownerRoot == null ? null : ownerRoot.getEffect();
            GaussianBlur blur = new GaussianBlur(9);
            if (ownerRoot != null) {
                ownerRoot.setEffect(blur);
            }
            stage.setOnHidden(event -> {
                if (ownerRoot != null && ownerRoot.getEffect() == blur) {
                    ownerRoot.setEffect(previousEffect);
                }
            });
            stage.setOnShown(event -> ModalPositioning.centerOnOwner(stage, owner));
            stage.setScene(scene);
            stage.setResizable(false);
            controller.setStage(stage);
            stage.show();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open game setup", e);
        }
    }

    public void startMatch(int rounds, int seconds, String selectedMode) {
        try {
            List<GameDao.MovieInfo> movies = GameDao.loadPlayableMovies("movie");
            if (movies.isEmpty()) {
                return;
            }
            totalRounds = Math.max(1, rounds);
            secondsPerRound = Math.max(10, seconds);
            mode = GameDao.MODE_SEARCH.equals(selectedMode)
                    ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
            deck = buildDeck(movies, totalRounds);
            choiceTitles = GameDao.loadChoiceTitles("movie", 14);
            userId = Session.userId() > 0 ? Session.userId() : GameDao.currentUserId();
            matchId = GameDao.startMatch(userId, mode, totalRounds);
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
        GameDao.MovieInfo movie = deck.get(roundIndex);
        try {
            long roundId = GameDao.startRound(matchId, roundIndex + 1,
                    movie.contentId(), movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId());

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
        } catch (Exception e) {
            throw new IllegalStateException("Could not start round", e);
        }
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
        Navigator.clear("movie");
        Navigator.go("movie");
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
        Navigator.go("movie");
    }

    private void disposeRound() {
        if (currentRound != null) {
            currentRound.dispose();
            currentRound = null;
        }
    }
}
