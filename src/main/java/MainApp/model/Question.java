package MainApp.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side prepared question. The correct position and provider identities
 * stay in this object and are never included in the public option list handed
 * to the player.
 */
public record Question(long cacheId, int correctContentId, String difficulty,
                       int correctPosition, List<QuestionOption> options,
                       String generatorVersion) {

    public boolean isCorrect(int position) {
        return position == correctPosition;
    }

    public boolean isCorrectPosition(int position) {
        return position == correctPosition;
    }

    /** Titles of all wrong answers, ready for the existing multiple-choice UI. */
    public List<String> distractorTitles() {
        List<String> titles = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).position() == correctPosition) {
                continue;
            }
            QuestionOption option = options.get(i);
            if (option.title() != null && !option.title().isBlank()) {
                titles.add(option.title());
            }
        }
        return titles;
    }
}
