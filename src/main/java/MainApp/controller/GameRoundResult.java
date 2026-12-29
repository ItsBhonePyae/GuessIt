package MainApp.controller;

/**
 * Everything a finished round contributes to the match log and the result page.
 * {@code cacheId} and {@code selectedPosition} are the only multiple-choice
 * client inputs sent to the server answer transaction.
 */
public record GameRoundResult(
        long roundId,
        int roundNumber,
        int contentId,
        String movieTitle,
        int sceneId,
        int sceneNumber,
        int scenesViewed,
        int hintsUsed,
        boolean correct,
        boolean skipped,
        int points,
        int exp,
        int timeTakenMs,
        String guessText,
        String mode,
        boolean perfect,
        long cacheId,
        Integer selectedPosition) {

    public GameRoundResult {
        guessText = guessText == null ? "" : guessText;
    }

    /** Convenience constructor for search-mode and skipped rounds. */
    public GameRoundResult(long roundId, int roundNumber, int contentId, String movieTitle,
                           int sceneId, int sceneNumber, int scenesViewed, int hintsUsed,
                           boolean correct, boolean skipped, int points, int exp,
                           int timeTakenMs, String guessText, String mode, boolean perfect) {
        this(roundId, roundNumber, contentId, movieTitle, sceneId, sceneNumber,
                scenesViewed, hintsUsed, correct, skipped, points, exp, timeTakenMs,
                guessText, mode, perfect, 0L, null);
    }
}
