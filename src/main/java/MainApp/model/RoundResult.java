package MainApp.model;

/** Scored outcome of a single round. */
public record RoundResult(String answer, boolean correct, int points,
                          int hintsUsed, int scenesUsed, int secondsLeft) {
}
