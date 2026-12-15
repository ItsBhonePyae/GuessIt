package MainApp.model;

import java.util.List;

/** One round: the hidden answer, the scene clip and the answer choices. */
public record Question(String answer, String clipPath, List<String> choices) {
}
