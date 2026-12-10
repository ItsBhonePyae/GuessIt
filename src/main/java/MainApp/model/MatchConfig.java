package MainApp.model;

/** Settings chosen in the game-setup dialog. */
public record MatchConfig(String contentType, int rounds, int seconds,
                          boolean multipleChoice, boolean hintsEnabled) {
}
