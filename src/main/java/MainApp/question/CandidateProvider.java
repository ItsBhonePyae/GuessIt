package MainApp.question;

import java.util.List;

/** Live-search provider for one content type (movie, song, celebrity). */
public interface CandidateProvider {

    /** Provider key stored in content_external_id/question_cache_option. */
    String providerKey();

    /** Fetches the correct answer's metadata live from the provider. */
    Candidate fetchAnswer(String externalId) throws ProviderException;

    /**
     * Searches live distractors for the answer. {@code widen} is 0 on the first
     * attempt and 1 after widening the year range once.
     */
    default List<Candidate> searchLive(Candidate answer, int widen) throws ProviderException {
        return searchLive(answer, widen, "all");
    }

    /** Category-aware search: {@code all}, {@code domestic} or {@code international}. */
    List<Candidate> searchLive(Candidate answer, int widen, String category)
            throws ProviderException;

    /** Optional provider confirmation of the five chosen distractors. */
    default boolean confirmChosen(Candidate answer, List<Candidate> chosen)
            throws ProviderException {
        return true;
    }

    /**
     * Returns the chosen distractors the provider can confirm, in order.
     * Providers that verify distractors individually can drop the ones that
     * fail and let the caller substitute other valid candidates instead of
     * failing the whole question.
     */
    default List<Candidate> confirmedChosen(Candidate answer, List<Candidate> chosen)
            throws ProviderException {
        return chosen == null || chosen.isEmpty() || !confirmChosen(answer, chosen)
                ? List.of() : List.copyOf(chosen);
    }
}
