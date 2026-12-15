package MainApp.controller;

/**
 * Everything a finished round contributes to the match log and the result page.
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
        boolean perfect) {
}
