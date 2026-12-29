package MainApp.service;

import MainApp.model.Question;

/**
 * Player-side lookup into the persistent, content-scoped question cache.
 * Questions are generated only by admin-side sync jobs; this service never
 * calls a provider, waits on a search or creates cache rows.
 */
public final class QuestionPrefetchService {

    private QuestionPrefetchService() {
    }

    /**
     * Returns a stored question variant for the round's content, or {@code null}
     * when the admin-side generation has not stored one yet.
     */
    public static Question ensureNow(QuestionService.RoundPlan plan, int userId) {
        if (plan == null || plan.contentId() <= 0) {
            return null;
        }
        return QuestionService.findStoredForContent(plan.contentId());
    }
}
