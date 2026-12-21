package MainApp.controller;

import MainApp.dao.GameDao;
import MainApp.model.MatchConfig;
import MainApp.model.User;
import MainApp.tmdb.TmdbClient;
import MainApp.util.Levels;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Orchestrates a match: setup â†’ rounds â†’ result. Ports MovieMatchApp's flow. */
public final class GameHost {

    private GameHost() {
    }

    private int roundIndex;
    private int totalRounds;
    private int secondsPerRound;
    private String mode = GameDao.MODE_CHOICE;
    private List<GameDao.MovieInfo> deck = new ArrayList<>();
    private List<String> choiceTitles = new ArrayList<>();
    private final Map<String, List<String>> genreTitles = new ConcurrentHashMap<>();
    private final Set<String> prefetchedGenres = ConcurrentHashMap.newKeySet();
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
    private String contentType = "movie";

    public static void openSetup() {
        openSetup("movie");
    }

    public static void openSetup(String type) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/GameSetup.fxml"));
            Parent root = loader.load();
            GameSetupController controller = loader.getController();
            GameHost host = new GameHost();
            host.contentType = "song".equalsIgnoreCase(type) ? "song" : "movie";
            java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
            for (String category : new String[]{"all", "international", "domestic"}) {
                counts.put(category, GameDao.countPlayableMovies(host.contentType, category));
            }
            controller.init(host, counts, host.contentType);

            Stage stage = new Stage(StageStyle.TRANSPARENT);
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(Navigator.stage());
            stage.setTitle("Game settings");
            Scene scene = new Scene(root, 680, 560, Color.TRANSPARENT);
            MainApp.util.Theme.apply(scene);
            // GameSetup follows the active player palette (Light / Dark).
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

    public void startMatch(int rounds, int seconds, String selectedMode) {
        startMatch(rounds, seconds, selectedMode, "all");
    }

    public void startMatch(int rounds, int seconds, String selectedMode, String category) {
        try {
            List<GameDao.MovieInfo> movies = GameDao.loadPlayableMovies(contentType, category);
            if (movies.isEmpty()) {
                return;
            }
            totalRounds = Math.max(1, rounds);
            secondsPerRound = Math.max(10, seconds);
            mode = GameDao.MODE_SEARCH.equals(selectedMode)
                    ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
            deck = buildDeck(movies, totalRounds);
            choiceTitles = GameDao.loadChoiceTitles(contentType, 14);
            buildGenrePools(movies);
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
        GameDao.MovieInfo movie = deck.get(roundIndex);
        try {
            // Resuming reuses the round row that was left open, so a round is
            // never logged twice; its points are written into that same row.
            long roundId = GameDao.openRound(matchId, roundIndex + 1);
            if (roundId <= 0) {
                roundId = GameDao.startRound(matchId, roundIndex + 1,
                        movie.contentId(),
                        movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId());
            }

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
            play.setChoiceSource(() -> choicePool(movie));
            play.startRound(new MoviePlay.RoundConfig(roundId, roundIndex + 1, totalRounds,
                    mode, scenes, movie.hints(), pickChoices(movie),
                    suggestions, movie.title(), movie.contentId(), secondsPerRound, streak,
                    contentType, movie.posterFile()));
            currentRound = play;
            persistResume();
            Navigator.show(root, "play", play);
        } catch (Exception e) {
            throw new IllegalStateException("Could not start round", e);
        }
    }

    /** All titles that may appear as options: same genre first, then the rest. */
    private List<String> choicePool(GameDao.MovieInfo movie) {
        List<String> pool = new ArrayList<>();
        String genre = movie.genre();
        if (genre != null) {
            List<String> sameGenre = genreTitles.get(genre);
            if (sameGenre != null) {
                synchronized (sameGenre) {
                    pool.addAll(sameGenre);
                }
            }
        }
        pool.addAll(choiceTitles);
        return pool;
    }

    private List<String> pickChoices(GameDao.MovieInfo movie) {
        Set<String> seen = new HashSet<>();
        seen.add(normalize(movie.title()));
        List<String> pool = new ArrayList<>(choicePool(movie));
        Collections.shuffle(pool);

        List<String> choices = new ArrayList<>();
        for (String title : pool) {
            if (title == null || title.isBlank() || !seen.add(normalize(title))) {
                continue;
            }
            choices.add(title);
            if (choices.size() == 5) {
                break;
            }
        }
        return choices;
    }

    /**
     * Collects titles per genre for the multiple-choice distractors. The local
     * library is instant; the provider (TMDB for movies, Genius for songs) is
     * widened in the background and skipped when it is not configured.
     */
    private void buildGenrePools(List<GameDao.MovieInfo> movies) {
        genreTitles.clear();
        prefetchedGenres.clear();
        for (GameDao.MovieInfo movie : movies) {
            if (movie.genre() != null && !movie.genre().isBlank()) {
                genreTitles.computeIfAbsent(movie.genre(),
                                key -> Collections.synchronizedList(new ArrayList<>()))
                        .add(movie.title());
            }
        }
        for (String genre : new ArrayList<>(genreTitles.keySet())) {
            prefetchGenre(genre);
        }
    }

    /** Pulls more same-genre titles: TMDB for movies, Genius for songs. */
    private void prefetchGenre(String genre) {
        if (genre == null || genre.isBlank() || !prefetchedGenres.add(genre)) {
            return;
        }
        Thread thread = new Thread(() -> {
            try {
                List<String> found;
                if ("song".equals(contentType)) {
                    found = MainApp.genius.GeniusClient.search(genre).stream()
                            .map(MainApp.genius.GeniusSong::title)
                            .filter(title -> title != null && !title.isBlank())
                            .distinct()
                            .limit(14)
                            .toList();
                } else {
                    if (!TmdbClient.configured()) return;
                    found = TmdbClient.discoverTitlesByGenre(genre, 14);
                }
                if (found.isEmpty()) return;
                List<String> pool = genreTitles.computeIfAbsent(genre,
                        key -> Collections.synchronizedList(new ArrayList<>()));
                synchronized (pool) {
                    for (String title : found) {
                        if (!pool.contains(title)) {
                            pool.add(title);
                        }
                    }
                }
            } catch (Exception ignored) {
                // The local titles still work.
            }
        }, "genre-choice-prefetch");
        thread.setDaemon(true);
        thread.start();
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
            User signedIn = Session.user();
            if (signedIn != null && signedIn.id() == userId) {
                int updatedExp = signedIn.totalExp() + totalExp;
                Session.signIn(new User(signedIn.id(), signedIn.username(),
                        signedIn.email(), signedIn.status(), signedIn.role(),
                        Levels.levelFor(updatedExp), updatedExp,
                        signedIn.twoFactorEnabled()));
            }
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
            Navigator.show(root, "result", controller);
        } catch (IOException e) {
            throw new IllegalStateException("Could not open results", e);
        }
    }

    public void playAgain() {
        openSetup(contentType);
    }

    /** Offers to continue an unfinished match after login. Returns true when it resumed. */
    public static boolean offerResume(int userId) {
        try {
            GameDao.ResumableMatch match = GameDao.resumableMatch(userId);
            if (match == null) {
                return false;
            }
            return switch (MatchResumeDialog.show(match)) {
                case RESUME -> {
                    if (resumeMatch(match)) {
                        yield true;
                    }
                    GameDao.abandonMatch(match.matchId());
                    yield false;
                }
                case DISCARD -> {
                    GameDao.abandonMatch(match.matchId());
                    yield false;
                }
                // "Later" keeps the saved match for the next login.
                case LATER -> false;
            };
        } catch (Exception e) {
            return false;
        }
    }

    /** Rebuilds a match from its saved progress and shows the current round. */
    public static boolean resumeMatch(GameDao.ResumableMatch saved) {
        try {
            GameHost host = new GameHost();
            host.contentType = "song".equalsIgnoreCase(saved.contentType()) ? "song" : "movie";
            host.matchId = saved.matchId();
            host.userId = Session.userId() > 0 ? Session.userId() : GameDao.currentUserId();
            host.restoreState(saved.resumeState());
            host.startedAt = System.nanoTime();
            // Sessions are single use: end the old one and attach a fresh one
            // to the same match row (no duplicate game_match entry).
            GameDao.rotateMatchSession(saved.matchId(), host.userId);
            host.playRound();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Writes the current round, score and deck order so the match can be
     * resumed after the window is closed.
     */
    private void persistResume() {
        if (matchId == 0) {
            return;
        }
        StringBuilder state = new StringBuilder("v1");
        state.append('|').append(roundIndex);
        state.append('|').append(mode);
        state.append('|').append(secondsPerRound);
        state.append('|').append(totalScore);
        state.append('|').append(totalExp);
        state.append('|').append(correctRounds);
        state.append('|').append(hintsUsed);
        state.append('|').append(streak);
        state.append('|').append(bestStreak);
        state.append('|');
        for (int i = 0; i < deck.size(); i++) {
            if (i > 0) {
                state.append(',');
            }
            state.append(deck.get(i).contentId());
        }
        try {
            GameDao.saveResumeState(matchId, state.toString());
        } catch (Exception ignored) {
            // Losing resume data must never stop the match.
        }
    }

    private void restoreState(String state) throws Exception {
        String[] parts = state == null ? new String[0] : state.split("\\|", -1);
        if (parts.length < 11 || !"v1".equals(parts[0])) {
            throw new IllegalStateException("Unsupported saved match.");
        }
        roundIndex = Integer.parseInt(parts[1]);
        mode = GameDao.MODE_SEARCH.equals(parts[2])
                ? GameDao.MODE_SEARCH : GameDao.MODE_CHOICE;
        secondsPerRound = Integer.parseInt(parts[3]);
        totalScore = Integer.parseInt(parts[4]);
        totalExp = Integer.parseInt(parts[5]);
        correctRounds = Integer.parseInt(parts[6]);
        hintsUsed = Integer.parseInt(parts[7]);
        streak = Integer.parseInt(parts[8]);
        bestStreak = Integer.parseInt(parts[9]);

        Map<Integer, GameDao.MovieInfo> byId = new java.util.HashMap<>();
        for (GameDao.MovieInfo movie : GameDao.loadPlayableMovies(contentType)) {
            byId.put(movie.contentId(), movie);
        }
        deck = new ArrayList<>();
        if (!parts[10].isBlank()) {
            for (String id : parts[10].split(",")) {
                GameDao.MovieInfo movie = byId.get(Integer.parseInt(id.trim()));
                if (movie != null) {
                    deck.add(movie);
                }
            }
        }
        if (deck.isEmpty() || roundIndex >= deck.size()) {
            throw new IllegalStateException("The saved match is no longer playable.");
        }
        totalRounds = deck.size();
        results.clear();
        choiceTitles = GameDao.loadChoiceTitles(contentType, 14);
        prefetchedGenres.clear();
        buildGenrePools(deck);
    }

    public void exitSetup() {
        Navigator.clear(lobbyKey());
        Navigator.go(lobbyKey());
    }

    public void done() {
        Navigator.clear(lobbyKey());
        Navigator.clear("play");
        Navigator.clear("result");
        Navigator.go(lobbyKey());
    }

    /** Content mode of the finished match: {@code movie} or {@code song}. */
    public String contentType() {
        return "song".equals(contentType) ? "song" : "movie";
    }

    /** Poster file of a content shown during this match, if it has one. */
    public String posterFileFor(int contentId) {
        for (GameDao.MovieInfo movie : deck) {
            if (movie.contentId() == contentId) {
                return movie.posterFile();
            }
        }
        return null;
    }

    private String lobbyKey() {
        return "song".equals(contentType) ? "song" : "movie";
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
        Navigator.clear(lobbyKey());
        Navigator.go(lobbyKey());
    }

    private void disposeRound() {
        if (currentRound != null) {
            currentRound.dispose();
            currentRound = null;
        }
    }
}
