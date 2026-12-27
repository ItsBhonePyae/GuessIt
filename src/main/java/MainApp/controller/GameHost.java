package MainApp.controller;

import MainApp.dao.DailyChallengeDao;
import MainApp.dao.GCoinDao;
import MainApp.dao.GameDao;
import MainApp.dao.StreakDao;
import MainApp.model.MatchConfig;
import MainApp.model.User;
import MainApp.tmdb.TmdbClient;
import MainApp.util.CelebrityPlayMusic;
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
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Orchestrates a match: setup â†’ rounds â†’ result. Ports MovieMatchApp's flow. */
public final class GameHost {

    private GameHost() {
    }

    private int roundIndex;
    private int totalRounds;
    private int secondsPerRound;
    private String mode = GameDao.MODE_CHOICE;
    private List<GameDao.MovieInfo> deck = new ArrayList<>();
    /** Content type of each deck entry; regular matches use one type throughout. */
    private final List<String> roundTypes = new ArrayList<>();
    private final Map<String, List<String>> choiceTitlesByType = new HashMap<>();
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
    private CelebrityPlay currentCelebrityRound;
    private String contentType = "movie";
    private boolean dailyChallenge;
    private LocalDate challengeDay;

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
            host.contentType = normalizeContentType(type);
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
            roundTypes.clear();
            for (int i = 0; i < deck.size(); i++) {
                roundTypes.add(contentType);
            }
            choiceTitlesByType.clear();
            choiceTitlesByType.put(contentType, GameDao.loadChoiceTitles(contentType, 14));
            buildGenrePools(deck);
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

    /**
     * Starts today's Daily Challenge: a single mixed match with one movie
     * round and one song round. A celebrity round is added silently when the
     * catalogue has playable celebrity content; the player is not told about
     * it ahead of time.
     */
    public static void startDailyChallenge() {
        GameHost host = new GameHost();
        host.contentType = "movie";
        host.dailyChallenge = true;
        host.startChallengeMatch();
    }

    private void startChallengeMatch() {
        try {
            List<GameDao.MovieInfo> movies = GameDao.loadPlayableMovies("movie");
            List<GameDao.MovieInfo> songs = GameDao.loadPlayableMovies("song");
            if (movies.isEmpty() || songs.isEmpty()) {
                throw new IllegalStateException("Daily Challenge is not ready yet.");
            }
            List<GameDao.MovieInfo> challengeDeck = new ArrayList<>();
            List<String> challengeTypes = new ArrayList<>();
            addRandomRound(challengeDeck, challengeTypes, movies, "movie");
            addRandomRound(challengeDeck, challengeTypes, songs, "song");
            List<GameDao.MovieInfo> celebrities = GameDao.loadPlayableMovies("celebrity");
            if (!celebrities.isEmpty()) {
                addRandomRound(challengeDeck, challengeTypes, celebrities, "celebrity");
            }
            deck = challengeDeck;
            roundTypes.clear();
            roundTypes.addAll(challengeTypes);
            totalRounds = deck.size();
            secondsPerRound = 60;
            mode = GameDao.MODE_CHOICE;
            choiceTitlesByType.clear();
            for (String type : new LinkedHashSet<>(roundTypes)) {
                choiceTitlesByType.put(type, GameDao.loadChoiceTitles(type, 14));
            }
            buildGenrePools(deck);
            userId = Session.userId() > 0 ? Session.userId() : GameDao.currentUserId();
            challengeDay = DailyChallengeDao.currentChallengeDay();
            // Marked as its own type so Daily Challenge runs stay out of history.
            matchId = GameDao.startMatch(userId, mode, totalRounds, "daily");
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
        } catch (SQLException e) {
            throw new IllegalStateException("Could not start Daily Challenge", e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not start Daily Challenge", e);
        }
    }

    private static void addRandomRound(List<GameDao.MovieInfo> rounds,
                                       List<String> types,
                                       List<GameDao.MovieInfo> pool,
                                       String type) {
        rounds.add(pool.get(ThreadLocalRandom.current().nextInt(pool.size())));
        types.add(type);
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
        String roundType = roundTypeAt(roundIndex);
        try {
            // Resuming reuses the round row that was left open, so a round is
            // never logged twice; its points are written into that same row.
            long roundId = GameDao.openRound(matchId, roundIndex + 1);
            if (roundId <= 0) {
                roundId = GameDao.startRound(matchId, roundIndex + 1,
                        movie.contentId(),
                        movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId());
            }

            List<String> suggestions = new ArrayList<>(choiceTitlesFor(roundType));
            suggestions.add(movie.title());
            Collections.sort(suggestions);

            if ("celebrity".equals(roundType)) {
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
                play.setGuessImage(MainApp.tmdb.PosterStore.load(movie.posterFile(), 900));
                play.startRound(new CelebrityPlay.RoundConfig(roundId, roundIndex + 1,
                        totalRounds, mode, movie.hints(), pickChoices(movie, roundType),
                        suggestions, movie.title(), movie.contentId(), secondsPerRound,
                        streak));
                currentCelebrityRound = play;
                persistResume();
                // Lofi background music runs for the whole celebrity match and
                // carries over to the next round; it is stopped when the match ends.
                CelebrityPlayMusic.start();
                Navigator.show(root, "play", play);
                return;
            }

            List<MoviePlay.SceneEntry> scenes = new ArrayList<>();
            for (GameDao.SceneInfo scene : movie.scenes()) {
                scenes.add(new MoviePlay.SceneEntry(
                        scene.sceneId(), MediaPath.resolve(scene.filePath())));
            }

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
            play.setChoiceSource(() -> choicePool(movie, roundType));
            play.startRound(new MoviePlay.RoundConfig(roundId, roundIndex + 1, totalRounds,
                    mode, scenes, movie.hints(), pickChoices(movie, roundType),
                    suggestions, movie.title(), movie.contentId(), secondsPerRound, streak,
                    roundType, movie.posterFile()));
            currentRound = play;
            persistResume();
            Navigator.show(root, "play", play);
        } catch (Exception e) {
            throw new IllegalStateException("Could not start round", e);
        }
    }

    private String roundTypeAt(int index) {
        return index >= 0 && index < roundTypes.size()
                ? roundTypes.get(index) : contentType;
    }

    private List<String> choiceTitlesFor(String type) {
        return choiceTitlesByType.computeIfAbsent(type == null ? contentType : type,
                key -> GameDao.loadChoiceTitles(key, 14));
    }

    private static String genreKey(String type, String genre) {
        return (type == null ? "" : type) + "\u0000" + (genre == null ? "" : genre);
    }

    /** All titles that may appear as options: same genre first, then the rest. */
    private List<String> choicePool(GameDao.MovieInfo movie, String roundType) {
        List<String> pool = new ArrayList<>();
        String genre = movie.genre();
        if (genre != null) {
            List<String> sameGenre = genreTitles.get(genreKey(roundType, genre));
            if (sameGenre != null) {
                synchronized (sameGenre) {
                    pool.addAll(sameGenre);
                }
            }
        }
        pool.addAll(choiceTitlesFor(roundType));
        return pool;
    }

    private List<String> pickChoices(GameDao.MovieInfo movie, String roundType) {
        Set<String> seen = new HashSet<>();
        seen.add(normalize(movie.title()));
        List<String> pool = new ArrayList<>(choicePool(movie, roundType));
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
        for (int i = 0; i < movies.size(); i++) {
            GameDao.MovieInfo movie = movies.get(i);
            String type = roundTypeAt(i);
            if (movie.genre() != null && !movie.genre().isBlank()) {
                genreTitles.computeIfAbsent(genreKey(type, movie.genre()),
                                key -> Collections.synchronizedList(new ArrayList<>()))
                        .add(movie.title());
            }
        }
        for (String key : new ArrayList<>(genreTitles.keySet())) {
            int separator = key.indexOf('\u0000');
            if (separator < 0) continue;
            prefetchGenre(key.substring(0, separator), key.substring(separator + 1));
        }
    }

    private static final ThreadPoolExecutor GENRE_PREFETCH = new ThreadPoolExecutor(
            2, 2, 30L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16),
            runnable -> {
                Thread thread = new Thread(runnable, "genre-choice-prefetch");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    /** Pulls more same-genre titles: TMDB for movies, Genius for songs. */
    private void prefetchGenre(String type, String genre) {
        String key = genreKey(type, genre);
        if (genre == null || genre.isBlank() || !prefetchedGenres.add(key)) {
            return;
        }
        GENRE_PREFETCH.execute(() -> {
            try {
                List<String> found;
                if ("song".equals(type)) {
                    found = MainApp.genius.GeniusClient.search(genre).stream()
                            .map(MainApp.genius.GeniusSong::title)
                            .filter(title -> title != null && !title.isBlank())
                            .distinct()
                            .limit(14)
                            .toList();
                } else if ("movie".equals(type)) {
                    if (!TmdbClient.configured()) return;
                    found = TmdbClient.discoverTitlesByGenre(genre, 14);
                } else {
                    return;
                }
                if (found.isEmpty()) return;
                List<String> pool = genreTitles.computeIfAbsent(key,
                        mapKey -> Collections.synchronizedList(new ArrayList<>()));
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
        });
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
        // The match is over: the celebrity background music ends here.
        CelebrityPlayMusic.stop();
        int seconds = (int) ((System.nanoTime() - startedAt) / 1_000_000_000L);
        int coinsEarned = 0;
        try {
            GameDao.finishMatch(matchId, correctRounds, totalScore, totalExp,
                    hintsUsed, bestStreak, seconds);
            GameDao.updateUserStats(userId, totalRounds, correctRounds, totalScore,
                    streak, bestStreak, totalExp);
            // Any finished match counts for today's daily streak.
            try {
                StreakDao.recordMatchPlayed(userId);
            } catch (Exception ignored) {
                // A streak write must never block the result page or exp update.
            }
            // Daily Challenge matches never award G-Coins.
            if (!dailyChallenge) {
                try {
                    coinsEarned = GCoinDao.addMatchCoins(userId, totalScore);
                } catch (Exception ignored) {
                    // A coin write must never block the result page.
                }
            }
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
        if (dailyChallenge) {
            try {
                DailyChallengeDao.markCompleted(userId,
                        challengeDay != null ? challengeDay
                                : DailyChallengeDao.currentChallengeDay());
            } catch (Exception ignored) {
                // Best effort; never block the result page.
            }
        }
        disposeRound();
        matchId = 0;
        try {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/Result.fxml"));
            Parent root = loader.load();
            ResultController controller = loader.getController();
            controller.init(this, results, totalRounds, totalScore, correctRounds,
                    bestStreak, hintsUsed, seconds, userId, coinsEarned);
            Navigator.show(root, "result", controller);
        } catch (IOException e) {
            throw new IllegalStateException("Could not open results", e);
        }
    }

    public void playAgain() {
        if (dailyChallenge) {
            done();
            return;
        }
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
            host.contentType = normalizeContentType(saved.contentType());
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
        if (matchId == 0 || dailyChallenge) {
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

        Map<Integer, GameDao.MovieInfo> movieById = new java.util.HashMap<>();
        for (GameDao.MovieInfo movie : GameDao.loadPlayableMovies(contentType)) {
            movieById.put(movie.contentId(), movie);
        }
        Map<Integer, GameDao.MovieInfo> songById = "song".equals(contentType)
                ? Map.of() : new java.util.HashMap<>();
        if (!"song".equals(contentType)) {
            for (GameDao.MovieInfo movie : GameDao.loadPlayableMovies("song")) {
                songById.put(movie.contentId(), movie);
            }
        }
        Map<Integer, GameDao.MovieInfo> byId = new java.util.HashMap<>(movieById);
        byId.putAll(songById);
        deck = new ArrayList<>();
        roundTypes.clear();
        if (!parts[10].isBlank()) {
            for (String id : parts[10].split(",")) {
                GameDao.MovieInfo movie = byId.get(Integer.parseInt(id.trim()));
                if (movie != null) {
                    deck.add(movie);
                    roundTypes.add(contentType);
                }
            }
        }
        if (deck.isEmpty() || roundIndex >= deck.size()) {
            throw new IllegalStateException("The saved match is no longer playable.");
        }
        totalRounds = deck.size();
        results.clear();
        choiceTitlesByType.clear();
        choiceTitlesByType.put(contentType, GameDao.loadChoiceTitles(contentType, 14));
        prefetchedGenres.clear();
        buildGenrePools(deck);
    }

    public void exitSetup() {
        Navigator.clear(lobbyKey());
        Navigator.go(lobbyKey());
    }

    public void done() {
        CelebrityPlayMusic.stop();
        Navigator.clear(lobbyKey());
        Navigator.clear("play");
        Navigator.clear("result");
        Navigator.go(lobbyKey());
    }

    /** Content mode of the finished match: {@code movie}, {@code song} or {@code celebrity}. */
    public String contentType() {
        return normalizeContentType(contentType);
    }

    private static String normalizeContentType(String type) {
        if ("song".equalsIgnoreCase(type)) return "song";
        if ("celebrity".equalsIgnoreCase(type)) return "celebrity";
        return "movie";
    }

    public boolean isDailyChallenge() {
        return dailyChallenge;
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
        if (dailyChallenge) {
            return "menu";
        }
        return normalizeContentType(contentType);
    }

    private void abandon() {
        CelebrityPlayMusic.stop();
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
        if (currentCelebrityRound != null) {
            currentCelebrityRound.dispose();
            currentCelebrityRound = null;
        }
    }
}
