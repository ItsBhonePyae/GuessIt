package MainApp.controller;

import MainApp.dao.DailyChallengeDao;
import MainApp.dao.GCoinDao;
import MainApp.dao.GameDao;
import MainApp.dao.QuestionCacheDao;
import MainApp.dao.StreakDao;
import MainApp.model.MatchConfig;
import MainApp.model.Question;
import MainApp.model.QuestionOption;
import MainApp.model.User;
import MainApp.service.QuestionPrefetchService;
import MainApp.service.QuestionService;
import MainApp.util.CelebrityPlayMusic;
import MainApp.util.Levels;
import MainApp.util.MediaPath;
import MainApp.util.ModalPositioning;
import MainApp.util.Navigator;
import MainApp.util.Session;
import javafx.application.Platform;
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
import java.util.function.Consumer;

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

    /** Public options + server-side answer checker for one round. */
    private record ChoiceSetup(List<QuestionOption> options, AnswerValidator validator) {
    }

    private enum RoundState { READY, SKIP }

    /** A round prepared off the FX thread, ready to be shown on it. */
    private record PreparedRound(RoundState state, GameDao.MovieInfo movie,
                                 long roundId, int roundNumber, String roundType,
                                 Question question, List<QuestionOption> publicOptions,
                                 long cacheId, AnswerValidator validator) {
    }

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
            presentRound(prepareNewMatch(rounds, seconds, selectedMode, category));
        } catch (Exception e) {
            throw new IllegalStateException("Could not start match", e);
        }
    }

    /**
     * Starts a match without blocking the FX thread while the first live
     * question is built. Callbacks run on the FX thread; {@code onReady} runs
     * after the first round is shown (or the unavailable-mode flow finishes).
     */
    public void startMatchAsync(int rounds, int seconds, String selectedMode, String category,
                                Runnable onReady, Consumer<Throwable> onError) {
        Thread worker = new Thread(() -> {
            PreparedRound prepared;
            try {
                prepared = prepareNewMatch(rounds, seconds, selectedMode, category);
            } catch (Throwable error) {
                cleanupFailedMatch();
                Platform.runLater(() -> {
                    if (onError != null) {
                        onError.accept(error);
                    }
                });
                return;
            }
            PreparedRound toPresent = prepared;
            Platform.runLater(() -> {
                try {
                    presentRound(toPresent);
                    if (onReady != null) {
                        onReady.run();
                    }
                } catch (Throwable error) {
                    cleanupFailedMatch();
                    if (onError != null) {
                        onError.accept(error);
                    }
                }
            });
        }, "guessit-match-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    private PreparedRound prepareNewMatch(int rounds, int seconds, String selectedMode,
                                          String category) throws Exception {
        List<GameDao.MovieInfo> movies = GameDao.loadPlayableMovies(contentType, category);
        if (movies.isEmpty()) {
            return null;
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
        return prepareRound(0);
    }

    /** Best-effort rollback when asynchronous preparation fails. */
    private void cleanupFailedMatch() {
        if (matchId == 0) {
            return;
        }
        long failedMatchId = matchId;
        matchId = 0;
        try {
            GameDao.abandonMatch(failedMatchId);
        } catch (Exception ignored) {
            // Best effort.
        }
    }

    /**
     * Starts today's Daily Challenge: a single mixed match with one movie
     * round, one song round, and one celebrity round when the catalogue has
     * playable celebrity content.
     */
    public static void startDailyChallenge() {
        GameHost host = new GameHost();
        host.contentType = "movie";
        host.dailyChallenge = true;
        host.startChallengeMatch();
    }

    /**
     * Same as {@link #startDailyChallenge()} but prepares the match off the FX
     * thread so a spinner can stay animated while the first live question builds.
     */
    public static void startDailyChallengeAsync(Runnable onReady, Consumer<Throwable> onError) {
        GameHost host = new GameHost();
        host.contentType = "movie";
        host.dailyChallenge = true;
        Thread worker = new Thread(() -> {
            PreparedRound prepared;
            try {
                prepared = host.prepareChallengeMatch();
            } catch (Throwable error) {
                host.cleanupFailedMatch();
                Platform.runLater(() -> {
                    if (onError != null) {
                        onError.accept(error);
                    }
                });
                return;
            }
            PreparedRound toPresent = prepared;
            Platform.runLater(() -> {
                try {
                    host.presentRound(toPresent);
                    if (onReady != null) {
                        onReady.run();
                    }
                } catch (Throwable error) {
                    host.cleanupFailedMatch();
                    if (onError != null) {
                        onError.accept(error);
                    }
                }
            });
        }, "guessit-daily-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    private void startChallengeMatch() {
        try {
            presentRound(prepareChallengeMatch());
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not start Daily Challenge", e);
        }
    }

    private PreparedRound prepareChallengeMatch() throws Exception {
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
        return prepareRound(0);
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
        try {
            presentRound(prepareRound(roundIndex));
        } catch (Exception e) {
            throw new IllegalStateException("Could not start round", e);
        }
    }

    /** Opens/creates the round row and builds its live question without touching the UI. */
    private PreparedRound prepareRound(int index) throws Exception {
        if (index < 0 || index >= deck.size()) {
            return null;
        }
        GameDao.MovieInfo movie = deck.get(index);
        String roundType = roundTypeAt(index);
        int roundNumber = index + 1;
        // Resuming reuses the round row that was left open, so a round is
        // never logged twice; its points are written into that same row.
        long roundId = GameDao.openRound(matchId, roundNumber);
        if (roundId <= 0) {
            roundId = GameDao.startRound(matchId, roundNumber,
                    movie.contentId(),
                    movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId());
        }

        if (!GameDao.MODE_CHOICE.equals(mode)) {
            return new PreparedRound(RoundState.READY, movie, roundId, roundNumber,
                    roundType, null, List.of(), 0L, titleValidator(movie.title()));
        }

        int firstSceneId = movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId();
        Question question = null;
        long boundCacheId = 0L;
        try {
            boundCacheId = GameDao.findRoundCacheId(roundId);
        } catch (SQLException ignored) {
            boundCacheId = 0L;
        }
        if (boundCacheId > 0) {
            try {
                QuestionCacheDao.CachedQuestion row = QuestionCacheDao.findById(boundCacheId);
                if (row != null && row.contentId() == movie.contentId()) {
                    String savedOrder = null;
                    try {
                        savedOrder = GameDao.findRoundOrder(roundId);
                    } catch (SQLException ignored) {
                        savedOrder = null;
                    }
                    QuestionService.PlayableQuestion played = QuestionService.presentForPlay(
                            QuestionService.toQuestion(row), savedOrder);
                    if (played != null
                            && QuestionService.validateQuestionShape(played.question())
                            && played.question().options().size()
                                    == QuestionService.DEFAULT_OPTION_COUNT) {
                        GameDao.bindRoundPresentation(roundId, boundCacheId,
                                played.optionOrder());
                        question = played.question();
                    }
                }
            } catch (SQLException ignored) {
                question = null;
            }
        }
        if (question == null) {
            QuestionService.RoundPlan plan = new QuestionService.RoundPlan(
                    matchId, roundNumber, movie.contentId(),
                    firstSceneId > 0 ? firstSceneId : null,
                    QuestionService.DEFAULT_DIFFICULTY, movie.hints());
            Question stored = null;
            try {
                stored = QuestionPrefetchService.ensureNow(plan, userId);
            } catch (RuntimeException ignored) {
                stored = null;
            }
            if (stored == null) {
                // No stored cache row exists for this content yet. Gameplay never
                // calls providers; the round is skipped until admin-side cache
                // generation has stored a question.
                return new PreparedRound(RoundState.SKIP, movie, roundId, roundNumber,
                        roundType, null, List.of(), 0L, null);
            }
            QuestionService.PlayableQuestion played =
                    QuestionService.presentForPlay(stored, null);
            if (played == null
                    || !QuestionService.validateQuestionShape(played.question())
                    || played.question().options().size()
                            != QuestionService.DEFAULT_OPTION_COUNT) {
                return new PreparedRound(RoundState.SKIP, movie, roundId, roundNumber,
                        roundType, null, List.of(), 0L, null);
            }
            try {
                GameDao.bindRoundPresentation(roundId, stored.cacheId(),
                        played.optionOrder());
            } catch (SQLException ignored) {
                return new PreparedRound(RoundState.SKIP, movie, roundId, roundNumber,
                        roundType, null, List.of(), 0L, null);
            }
            question = played.question();
        }
        return new PreparedRound(RoundState.READY, movie, roundId, roundNumber,
                roundType, question, List.copyOf(question.options()), question.cacheId(),
                validatorFor(question, movie));
    }

    /** Shows a prepared round on the FX thread. */
    private void presentRound(PreparedRound prepared) {
        if (prepared == null) {
            return;
        }
        if (prepared.state == RoundState.SKIP) {
            recordUnpreparableRound(prepared.roundId, prepared.movie);
            return;
        }

        GameDao.MovieInfo movie = prepared.movie;
        String roundType = prepared.roundType;
        int roundNumber = prepared.roundNumber;
        long roundId = prepared.roundId;
        List<String> suggestions = new ArrayList<>();
        suggestions.add(movie.title());
        Collections.sort(suggestions);

        if ("celebrity".equals(roundType)) {
            FXMLLoader loader = new FXMLLoader(
                    GameHost.class.getResource("/fxml/MainApp/PlayCelebrity.fxml"));
            Parent root;
            try {
                root = loader.load();
            } catch (IOException e) {
                throw new IllegalStateException("Could not load celebrity round", e);
            }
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
            play.startRound(new CelebrityPlay.RoundConfig(roundId, roundNumber,
                    totalRounds, mode, movie.hints(), prepared.publicOptions, suggestions,
                    movie.contentId(), prepared.cacheId, secondsPerRound, streak,
                    prepared.validator));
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
        Parent root;
        try {
            root = loader.load();
        } catch (IOException e) {
            throw new IllegalStateException("Could not load round", e);
        }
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
        play.startRound(new MoviePlay.RoundConfig(roundId, roundNumber, totalRounds,
                mode, scenes, movie.hints(), prepared.publicOptions, suggestions,
                movie.contentId(), prepared.cacheId, secondsPerRound, streak, roundType,
                movie.posterFile(), prepared.validator, userId));
        currentRound = play;
        persistResume();
        Navigator.show(root, "play", play);
    }

    private void recordUnpreparableRound(long roundId, GameDao.MovieInfo movie) {
        int sceneId = movie.scenes().isEmpty() ? 0 : movie.scenes().get(0).sceneId();
        GameRoundResult skipped = new GameRoundResult(
                roundId, roundIndex + 1, movie.contentId(), movie.title(),
                sceneId, 1, 0, 0, false, true, 0, 0, 0, "", mode, false);
        completeRound(skipped);
    }

    private static AnswerValidator validatorFor(Question question, GameDao.MovieInfo movie) {
        String serverTitle = movie.title();
        if (question != null && question.options() != null) {
            for (QuestionOption option : question.options()) {
                if (option.position() == question.correctPosition()
                        && option.title() != null && !option.title().isBlank()) {
                    serverTitle = option.title();
                    break;
                }
            }
        }
        final String correctTitle = serverTitle == null ? "" : serverTitle;
        return new AnswerValidator() {
            @Override
            public Result verify(Integer selectedPosition, String typedGuess) {
                boolean correct;
                if (selectedPosition != null) {
                    correct = question != null
                            && question.isCorrectPosition(selectedPosition);
                } else {
                    correct = titlesMatch(typedGuess, correctTitle);
                }
                return new Result(correct, correctTitle);
            }

            @Override
            public String correctAnswerTitle() {
                return correctTitle;
            }
        };
    }

    private static AnswerValidator titleValidator(String answerTitle) {
        final String correctTitle = answerTitle == null ? "" : answerTitle;
        return new AnswerValidator() {
            @Override
            public Result verify(Integer selectedPosition, String typedGuess) {
                boolean correct = selectedPosition == null
                        && titlesMatch(typedGuess, correctTitle);
                return new Result(correct, correctTitle);
            }

            @Override
            public String correctAnswerTitle() {
                return correctTitle;
            }
        };
    }

    private static boolean titlesMatch(String guess, String answer) {
        if (guess == null || answer == null || answer.isBlank()) {
            return false;
        }
        String normalizedGuess = normalize(guess);
        String normalizedAnswer = normalize(answer);
        return !normalizedGuess.isEmpty() && normalizedGuess.equals(normalizedAnswer);
    }

    private String roundTypeAt(int index) {
        return index >= 0 && index < roundTypes.size()
                ? roundTypes.get(index) : contentType;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase()
                .replaceAll("[^a-z0-9 ]", "").replaceAll("\\s+", " ").trim()
                .replaceFirst("^the ", "");
    }

    private void completeRound(GameRoundResult result) {
        GameRoundResult stored = result;
        boolean authoritativeChoice = GameDao.MODE_CHOICE.equals(mode)
                && result != null && result.cacheId() > 0;
        if (authoritativeChoice) {
            try {
                QuestionCacheDao.AnswerOutcome outcome = QuestionCacheDao.answer(
                        matchId, userId, result.roundId(), result.cacheId(),
                        result.selectedPosition(), result.guessText(), result.skipped(),
                        result.sceneId(), result.scenesViewed(), result.hintsUsed(),
                        result.points(), result.exp(), result.timeTakenMs());
                if (!outcome.applied()) {
                    boolean roundStillOpen = false;
                    try {
                        roundStillOpen = GameDao.openRound(matchId, result.roundNumber()) > 0;
                    } catch (Exception ignored) {
                        // Treat as already completed.
                    }
                    if (roundStillOpen && outcome.message() != null
                            && outcome.message().contains("no longer available")) {
                        // Resumed/expired prefetched question: rebuild this round.
                        playRound();
                    }
                    // Already answered (double submit) or rejected: never score twice.
                    return;
                }
                stored = new GameRoundResult(result.roundId(), result.roundNumber(),
                        result.contentId(), result.movieTitle(), result.sceneId(),
                        result.sceneNumber(), result.scenesViewed(), result.hintsUsed(),
                        outcome.correct(), result.skipped(), outcome.pointsAwarded(),
                        outcome.expAwarded(), result.timeTakenMs(), result.guessText(),
                        result.mode(), outcome.correct() && result.perfect(),
                        result.cacheId(), result.selectedPosition());
            } catch (Exception e) {
                // Answer transaction failed: do not score or advance silently.
                return;
            }
        } else {
            try {
                GameDao.finishRound(result.roundId(), result.sceneId(),
                        result.scenesViewed(), result.hintsUsed(), result.correct(),
                        result.skipped(), result.points(), result.exp(),
                        result.timeTakenMs());
                GameDao.saveGuess(result.roundId(), result.guessText(),
                        result.correct() ? result.contentId() : null, result.correct());
            } catch (Exception ignored) {
                // A failed log must never stop the match.
            }
        }
        results.add(stored);
        totalScore += stored.points();
        totalExp += stored.exp();
        hintsUsed += stored.hintsUsed();
        if (stored.correct()) {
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
    }

    public void exitSetup() {
        // Reuse the cached lobby instead of rebuilding it from FXML; onPageShown
        // refreshes its animations and top bar.
        Navigator.go(lobbyKey());
    }

    public void done() {
        CelebrityPlayMusic.stop();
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
        long abandonedMatchId = matchId;
        matchId = 0;
        disposeRound();
        if (abandonedMatchId != 0) {
            // Persist the abandonment off the FX thread so leaving a round
            // does not hitch the interface while the DB update runs.
            Thread worker = new Thread(() -> {
                try {
                    GameDao.abandonMatch(abandonedMatchId);
                } catch (Exception ignored) {
                    // Best effort.
                }
            }, "guessit-abandon-match");
            worker.setDaemon(true);
            worker.start();
        }
        Navigator.clear("play");
        // Keep the cached lobby (if present) and just navigate back to it;
        // rebuilding its FXML/ring/trailer on every leave caused the lag.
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
