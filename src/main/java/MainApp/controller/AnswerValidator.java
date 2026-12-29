package MainApp.controller;

/**
 * Server-side answer check used by the player screens. The controller sends
 * only the selected option (or typed text) and displays the returned result;
 * it never decides correctness on its own or trusts a client-supplied flag.
 */
@FunctionalInterface
public interface AnswerValidator {

    /** Verifies a selected option position and/or typed guess against server state. */
    Result verify(Integer selectedPosition, String typedGuess);

    /**
     * Reveals the correct answer title only after the round has ended
     * (submitted, skipped or timed out), for the feedback panel.
     */
    default String correctAnswerTitle() {
        return "";
    }

    record Result(boolean correct, String correctAnswerTitle) {
    }
}
