package MainApp.service;

import MainApp.dao.EnrichmentContentDao;
import MainApp.dao.ExternalIdDao;
import MainApp.dao.QuestionCacheDao;
import MainApp.model.ContentInfo;
import MainApp.model.Question;
import MainApp.model.QuestionOption;
import MainApp.question.Candidate;
import MainApp.question.CandidateFilter;
import MainApp.question.CandidateProvider;
import MainApp.question.CelebrityCandidateProvider;
import MainApp.question.MovieCandidateProvider;
import MainApp.question.ProviderErrors;
import MainApp.question.ProviderException;
import MainApp.question.QuestionSelector;
import MainApp.question.QuestionValidator;
import MainApp.question.SongCandidateProvider;
import MainApp.util.AssetTypes;
import MainApp.util.Normalization;
import MainApp.util.OptionOrder;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Live provider search question builder (guide sections 2-9), used only by
 * admin-side cache generation jobs and tests. Every stored question is built
 * from a fresh live provider search; provider results are never reused from
 * earlier searches, and distractors never come from the content table.
 *
 * <p>Player gameplay only reads {@link #findStoredForContent(int)} from the
 * persistent content-scoped cache and never calls a provider.</p>
 */
public final class QuestionService {

    private static final Logger LOG = Logger.getLogger(QuestionService.class.getName());

    public static final String GENERATOR_VERSION = "live-search-v1";
    public static final String DIFFICULTY_EASY = "easy";
    public static final String DIFFICULTY_MEDIUM = "medium";
    public static final String DIFFICULTY_HARD = "hard";
    public static final String DEFAULT_DIFFICULTY = DIFFICULTY_MEDIUM;

    public static final int MIN_OPTIONS = 6;
    public static final int DEFAULT_OPTION_COUNT = 6;
    public static final int DISTRACTOR_COUNT = DEFAULT_OPTION_COUNT - 1;
    /**
     * Enough valid candidates to fill the five distractor slots. A movie or
     * song candidate qualifies by sharing just one tag with the content, so
     * the pool no longer has to reach a large threshold before selection.
     */
    public static final int MIN_VALID_CANDIDATES = DISTRACTOR_COUNT;
    /** One stored question set per content; option order is shuffled per play. */
    public static final int CACHE_VARIANTS = 1;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final QuestionService DEFAULT = new QuestionService(defaultProviders());

    private final Map<String, CandidateProvider> providers;

    public QuestionService(Map<String, CandidateProvider> providers) {
        Map<String, CandidateProvider> copy = new LinkedHashMap<>();
        if (providers != null) {
            for (Map.Entry<String, CandidateProvider> entry : providers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.put(entry.getKey().trim().toLowerCase(Locale.ROOT),
                            entry.getValue());
                }
            }
        }
        this.providers = Collections.unmodifiableMap(copy);
    }

    private static Map<String, CandidateProvider> defaultProviders() {
        Map<String, CandidateProvider> map = new LinkedHashMap<>();
        map.put(AssetTypes.MOVIE, new MovieCandidateProvider());
        map.put(AssetTypes.SONG, new SongCandidateProvider());
        map.put(AssetTypes.CELEBRITY, new CelebrityCandidateProvider());
        return map;
    }

    public static QuestionService defaultService() {
        return DEFAULT;
    }

    /**
     * One content record to prepare. Content metadata, category and confirmed
     * provider ID are loaded from the database; the correct answer itself is
     * fetched live from its provider during admin-side generation.
     */
    public record RoundPlan(long matchId, int roundNumber, int contentId,
                            Integer sceneId, String difficulty, List<String> hints) {
        public RoundPlan {
            hints = hints == null ? null : List.copyOf(hints);
        }

        public RoundPlan(long matchId, int roundNumber, int contentId,
                         Integer sceneId, String difficulty) {
            this(matchId, roundNumber, contentId, sceneId, difficulty, null);
        }
    }

    /** A freshly built live question with its server-only option identities. */
    public record BuiltQuestion(int contentId, String difficulty, int correctPosition,
                                List<QuestionCacheDao.OptionRow> optionRows,
                                List<QuestionOption> publicOptions) {
        public Question toPublicQuestion(long cacheId) {
            return new Question(cacheId, contentId, difficulty, correctPosition,
                    publicOptions, GENERATOR_VERSION);
        }
    }

    /** Builds one live question for admin-side cache generation. */
    public BuiltQuestion buildLive(RoundPlan plan) throws ProviderException {
        return buildInternal(plan, true);
    }

    /**
     * Generates and stores the reusable question set for one content row.
     * Options are stored in a stable order; the random order is produced only
     * when a player starts a round, so one cache row covers every future play.
     * The build completes before previous active rows are replaced, so a
     * provider failure leaves existing cached questions intact.
     */
    public int generateContentCache(int contentId) throws ProviderException, SQLException {
        return generateContentCache(contentId, DEFAULT_DIFFICULTY, CACHE_VARIANTS);
    }

    public int generateContentCache(int contentId, String difficulty, int variantCount)
            throws ProviderException, SQLException {
        if (contentId <= 0) {
            throw new ProviderException("A valid content answer is required.");
        }
        String normalizedDifficulty = normalizeDifficulty(difficulty);
        List<String> hints;
        try {
            hints = EnrichmentContentDao.loadHints(contentId);
        } catch (SQLException e) {
            hints = List.of();
        }
        RoundPlan plan = new RoundPlan(0L, 1, contentId, null,
                normalizedDifficulty, hints);
        BuiltQuestion built = buildInternal(plan, true);
        QuestionCacheDao.VariantInput canonical = canonicalVariant(built);
        return QuestionCacheDao.replaceVariants(contentId, List.of(canonical));
    }

    /**
     * Generates and stores the reusable question set from five admin-entered
     * distractors plus the content title. No provider is searched or called.
     */
    public int generateManualContentCache(int contentId)
            throws ProviderException, SQLException {
        if (contentId <= 0) {
            throw new ProviderException("A valid content answer is required.");
        }
        ContentInfo info;
        try {
            info = EnrichmentContentDao.findInfo(contentId);
        } catch (SQLException e) {
            throw new ProviderException("Could not load the manual question content.", null, false, e);
        }
        if (info == null) {
            throw new ProviderException("The content record was not found.", null, false);
        }
        String type = AssetTypes.normalize(info.contentType());
        if (AssetTypes.EASTER_EGG.equals(type)) {
            throw new ProviderException("This content type has no multiple-choice questions.");
        }
        List<String> distractors = QuestionCacheDao.findManualDistractors(contentId);
        String error = validateManualDistractors(info.title(), distractors);
        if (error != null) {
            throw new ProviderException(error);
        }
        List<QuestionCacheDao.OptionRow> rows = new ArrayList<>();
        rows.add(new QuestionCacheDao.OptionRow(1, info.title().trim(), "",
                QuestionCacheDao.PROVIDER_MANUAL, "answer"));
        for (int i = 0; i < distractors.size(); i++) {
            rows.add(new QuestionCacheDao.OptionRow(i + 2, distractors.get(i).trim(), "",
                    QuestionCacheDao.PROVIDER_MANUAL, "distractor-" + (i + 1)));
        }
        QuestionCacheDao.VariantInput variant =
                new QuestionCacheDao.VariantInput(DEFAULT_DIFFICULTY, 1, rows);
        return QuestionCacheDao.replaceVariants(contentId, List.of(variant));
    }

    /** Static helper used by the admin save hook and sync-job worker. */
    public static int generateManualForContent(int contentId)
            throws ProviderException, SQLException {
        return DEFAULT.generateManualContentCache(contentId);
    }

    /**
     * Validates five manual distractors against the correct title using the
     * same duplicate rules as live-generated options.
     *
     * @return a user-facing error message, or {@code null} when valid
     */
    public static String validateManualDistractors(String correctTitle,
                                                   List<String> distractors) {
        String titleKey = Normalization.normalizeTitleForDuplicate(correctTitle);
        if (titleKey.isEmpty()) {
            return "Enter a title for the correct answer first.";
        }
        if (distractors == null || distractors.size() != DISTRACTOR_COUNT) {
            return "Enter exactly " + DISTRACTOR_COUNT + " wrong answers.";
        }
        Set<String> seen = new HashSet<>();
        seen.add(titleKey);
        for (int i = 0; i < distractors.size(); i++) {
            String value = distractors.get(i) == null ? "" : distractors.get(i).trim();
            if (value.isEmpty()) {
                return "Fill in distractor " + (i + 1) + ".";
            }
            if (value.length() > 255) {
                return "Distractor " + (i + 1) + " is too long (255 characters max).";
            }
            if (Normalization.isWikidataId(value)) {
                return "Distractor " + (i + 1) + " cannot be a raw Wikidata ID.";
            }
            String key = Normalization.normalizeTitleForDuplicate(value);
            if (key.isEmpty()) {
                return "Distractor " + (i + 1) + " is not a valid answer.";
            }
            if (!seen.add(key)) {
                return "Distractor " + (i + 1)
                        + " must be different from the title and other distractors.";
            }
        }
        return null;
    }

    private static QuestionCacheDao.VariantInput canonicalVariant(BuiltQuestion built) {
        List<QuestionCacheDao.OptionRow> rows = new ArrayList<>(built.optionRows());
        rows.sort(java.util.Comparator.comparing(
                row -> row.provider() + "|" + row.externalValue()));
        List<QuestionCacheDao.OptionRow> ordered = new ArrayList<>();
        int correctPosition = 0;
        for (int i = 0; i < rows.size(); i++) {
            QuestionCacheDao.OptionRow row = rows.get(i);
            int newPosition = i + 1;
            if (row.position() == built.correctPosition()) {
                correctPosition = newPosition;
            }
            ordered.add(new QuestionCacheDao.OptionRow(newPosition, row.title(),
                    row.subtitle(), row.provider(), row.externalValue()));
        }
        return new QuestionCacheDao.VariantInput(
                built.difficulty(), correctPosition, ordered);
    }

    /** Static helper used by the admin sync-job worker. */
    public static int generateForContent(int contentId) throws ProviderException, SQLException {
        return DEFAULT.generateContentCache(contentId);
    }

    private BuiltQuestion buildInternal(RoundPlan plan, boolean syncContent)
            throws ProviderException {
        if (plan == null || plan.contentId() <= 0) {
            throw new ProviderException("A valid content answer is required.");
        }
        ContentInfo info;
        try {
            info = EnrichmentContentDao.findInfo(plan.contentId());
        } catch (SQLException e) {
            throw new ProviderException("Could not load the correct answer.", null, false, e);
        }
        if (info == null || !info.questionEligible()) {
            throw providerUnavailableIneligible(info);
        }
        String type = AssetTypes.normalize(info.contentType());
        if (AssetTypes.EASTER_EGG.equals(type) || !providers.containsKey(type)) {
            throw new ProviderException("This content type has no multiple-choice questions.");
        }
        CandidateProvider provider = providers.get(type);
        String category = normalizeCategory(info.category());
        String difficulty = normalizeDifficulty(plan.difficulty());

        Answered answered = fetchAnswer(info, type, provider);
        Candidate answer = answered.candidate();

        if (syncContent) {
            // Refresh the correct answer's existing row from live metadata (own
            // transaction). A failure is logged and never stops building.
            try {
                ContentSyncService.update(info.contentId(), answer);
            } catch (SQLException | RuntimeException e) {
                LOG.log(Level.WARNING, "Live sync failed for content " + info.contentId(), e);
            }
        }

        List<String> hints = plan.hints();
        if (hints == null) {
            try {
                hints = EnrichmentContentDao.loadHints(info.contentId());
            } catch (SQLException e) {
                hints = List.of();
            }
        }

        ProviderException lastFailure = null;
        for (int widen = 0; widen <= 1; widen++) {
            List<Candidate> raw = provider.searchLive(answer, widen, category);
            List<Candidate> valid = CandidateFilter.apply(answer, raw, type, category);
            if (valid.size() < MIN_VALID_CANDIDATES) {
                lastFailure = ProviderErrors.insufficient(provider.providerKey(),
                        "Not enough quality candidates.");
                continue;
            }
            List<Candidate> picked = QuestionSelector.pickWithFallback(answer, valid, difficulty,
                    DISTRACTOR_COUNT, type);
            if (picked.size() < DISTRACTOR_COUNT) {
                lastFailure = ProviderErrors.insufficient(provider.providerKey(),
                        "Not enough diverse candidates.");
                continue;
            }
            // Keep only distractors the provider confirms (e.g. a song Genius
            // resolves to the same track as another option) and substitute
            // other valid candidates for any that were dropped.
            List<Candidate> confirmed = new ArrayList<>(
                    provider.confirmedChosen(answer, picked));
            if (confirmed.size() < DISTRACTOR_COUNT) {
                Set<Candidate> considered = new HashSet<>(picked);
                int extraChecks = 0;
                for (Candidate candidate : valid) {
                    if (confirmed.size() >= DISTRACTOR_COUNT
                            || extraChecks >= DISTRACTOR_COUNT * 3) {
                        break;
                    }
                    if (!considered.add(candidate)) {
                        continue;
                    }
                    extraChecks++;
                    if (provider.confirmedChosen(answer, List.of(candidate)).size() == 1) {
                        confirmed.add(candidate);
                    }
                }
            }
            if (confirmed.size() < DISTRACTOR_COUNT) {
                lastFailure = ProviderErrors.insufficient(provider.providerKey(),
                        "Provider confirmation failed.");
                continue;
            }
            List<Candidate> options = new ArrayList<>(confirmed);
            options.add(answer);
            Collections.shuffle(options, SECURE_RANDOM);
            if (!QuestionValidator.isValid(answer, options, hints)) {
                lastFailure = ProviderErrors.insufficient(provider.providerKey(),
                        "Question validation failed.");
                continue;
            }
            int correctPosition = options.indexOf(answer) + 1;
            if (correctPosition < 1 || correctPosition > DEFAULT_OPTION_COUNT) {
                continue;
            }
            List<QuestionCacheDao.OptionRow> rows = new ArrayList<>();
            for (int i = 0; i < options.size(); i++) {
                Candidate option = options.get(i);
                rows.add(new QuestionCacheDao.OptionRow(i + 1, option.title(),
                        option.subtitle(), option.provider(), option.externalId()));
            }
            return new BuiltQuestion(info.contentId(), difficulty, correctPosition,
                    List.copyOf(rows), publicOptions(options));
        }
        throw lastFailure != null ? lastFailure
                : new ProviderException("Not enough quality candidates.",
                        provider.providerKey(), false);
    }

    /**
     * Builds one live question for a test-supplied provider map without saving
     * a cache row.
     */
    public Question buildForTest(RoundPlan plan) throws ProviderException {
        return buildInternal(plan, true).toPublicQuestion(0L);
    }

    private record Answered(Candidate candidate, String sourceProvider) {
    }

    private Answered fetchAnswer(ContentInfo info, String type, CandidateProvider provider)
            throws ProviderException {
        if (AssetTypes.MOVIE.equals(type)) {
            String external = findExternalId(info.contentId(), FeatureKeysProvider.TMDB);
            if (external.isBlank()) {
                throw providerUnavailableIneligible(info);
            }
            return new Answered(provider.fetchAnswer(external), provider.providerKey());
        }
        if (AssetTypes.CELEBRITY.equals(type)) {
            String external = findExternalId(info.contentId(), FeatureKeysProvider.WIKIDATA);
            if (external.isBlank()) {
                throw providerUnavailableIneligible(info);
            }
            return new Answered(provider.fetchAnswer(external), provider.providerKey());
        }
        if (AssetTypes.SONG.equals(type)) {
            String itunes = findExternalId(info.contentId(), FeatureKeysProvider.ITUNES);
            if (!itunes.isBlank()) {
                return new Answered(provider.fetchAnswer(itunes), provider.providerKey());
            }
            String genius = findExternalId(info.contentId(), FeatureKeysProvider.GENIUS);
            if (!genius.isBlank() && provider instanceof SongCandidateProvider songs) {
                Candidate resolved = songs.fetchAnswerFromGenius(genius);
                return new Answered(resolved, FeatureKeysProvider.ITUNES);
            }
            throw providerUnavailableIneligible(info);
        }
        throw providerUnavailableIneligible(info);
    }

    private static ProviderException providerUnavailableIneligible(ContentInfo info) {
        if (info == null) {
            return new ProviderException("The content record was not found.", null, false);
        }
        return new ProviderException(
                "Content #" + info.contentId()
                        + " has no confirmed provider ID or is not eligible for multiple choice.",
                null, false);
    }

    private static String findExternalId(int contentId, String provider)
            throws ProviderException {
        try {
            String value = ExternalIdDao.findValue(contentId, provider);
            return value == null ? "" : value.trim();
        } catch (SQLException e) {
            throw new ProviderException("Could not load the confirmed provider ID.",
                    provider, false, e);
        }
    }

    private static final class FeatureKeysProvider {
        static final String TMDB = "tmdb";
        static final String GENIUS = "genius";
        static final String ITUNES = "itunes";
        static final String WIKIDATA = "wikidata";
    }

    /**
     * Returns a stored question variant for the player from the persistent
     * content cache. Never calls a provider and never exposes provider IDs.
     */
    public static Question findStoredForContent(int contentId) {
        try {
            QuestionCacheDao.CachedQuestion row =
                    QuestionCacheDao.findServeableForContent(contentId);
            return row == null ? null : toQuestion(row);
        } catch (SQLException e) {
            return null;
        }
    }

    /** A displayed question with the stored-option order used to build it. */
    public record PlayableQuestion(Question question, String optionOrder) {
    }

    /**
     * Shuffles stored option titles for a new play. The shuffle happens only
     * here when the player starts the content; the stored cache row is not
     * modified or duplicated.
     */
    public static PlayableQuestion presentForPlay(Question stored) {
        return presentForPlay(stored, null);
    }

    /**
     * Applies an existing round presentation order when resuming, or creates a
     * new secure random order when none was stored yet.
     */
    public static PlayableQuestion presentForPlay(Question stored, String existingOrder) {
        if (stored == null || stored.options() == null
                || stored.options().size() != DEFAULT_OPTION_COUNT) {
            return null;
        }
        List<QuestionOption> storedOptions = new ArrayList<>(stored.options());
        storedOptions.sort(java.util.Comparator.comparingInt(QuestionOption::position));
        Map<Integer, QuestionOption> byStoredPosition = new HashMap<>();
        for (QuestionOption option : storedOptions) {
            if (option != null) {
                byStoredPosition.put(option.position(), option);
            }
        }
        if (byStoredPosition.size() != DEFAULT_OPTION_COUNT) {
            return null;
        }
        List<Integer> order = OptionOrder.parse(existingOrder, DEFAULT_OPTION_COUNT);
        if (order == null) {
            order = new ArrayList<>();
            for (int i = 1; i <= DEFAULT_OPTION_COUNT; i++) {
                order.add(i);
            }
            Collections.shuffle(order, SECURE_RANDOM);
        }
        List<QuestionOption> displayed = new ArrayList<>();
        int correctPosition = 0;
        for (int i = 0; i < order.size(); i++) {
            int storedPosition = order.get(i);
            QuestionOption source = byStoredPosition.get(storedPosition);
            if (source == null) {
                return null;
            }
            displayed.add(new QuestionOption(i + 1, source.title(), source.subtitle()));
            if (storedPosition == stored.correctPosition()) {
                correctPosition = i + 1;
            }
        }
        if (correctPosition <= 0) {
            return null;
        }
        Question played = new Question(stored.cacheId(), stored.correctContentId(),
                stored.difficulty(), correctPosition, displayed, stored.generatorVersion());
        return new PlayableQuestion(played, OptionOrder.encode(order));
    }

    /** Converts a cache row into a server-side Question with public options only. */
    public static Question toQuestion(QuestionCacheDao.CachedQuestion row) {
        List<QuestionCacheDao.OptionRow> rows = new ArrayList<>(row.options());
        rows.sort(java.util.Comparator.comparingInt(QuestionCacheDao.OptionRow::position));
        List<QuestionOption> options = new ArrayList<>();
        for (QuestionCacheDao.OptionRow option : rows) {
            options.add(new QuestionOption(option.position(), option.title(),
                    option.subtitle()));
        }
        return new Question(row.cacheId(), row.contentId(), row.difficulty(),
                row.correctPosition(), options, GENERATOR_VERSION);
    }

    private static List<QuestionOption> publicOptions(List<Candidate> options) {
        List<QuestionOption> out = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            Candidate option = options.get(i);
            out.add(new QuestionOption(i + 1, option.title(), option.subtitle()));
        }
        return out;
    }

    public static String normalizeDifficulty(String difficulty) {
        String value = difficulty == null ? "" : difficulty.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case DIFFICULTY_EASY -> DIFFICULTY_EASY;
            case DIFFICULTY_HARD -> DIFFICULTY_HARD;
            default -> DIFFICULTY_MEDIUM;
        };
    }

    private static String normalizeCategory(String category) {
        if (category == null) {
            return "all";
        }
        String value = category.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "domestic", "international" -> value;
            default -> "all";
        };
    }

    /** Shape validation that does not touch the database. */
    public static boolean validateQuestionShape(Question question, int expectedOptionCount) {
        if (question == null || question.options() == null || question.options().isEmpty()) {
            return false;
        }
        List<QuestionOption> options = question.options();
        if (expectedOptionCount > 0 && options.size() != expectedOptionCount) {
            return false;
        }
        if (options.size() < 2) {
            return false;
        }
        int position = question.correctPosition();
        if (position < 1 || position > options.size()) {
            return false;
        }
        java.util.Set<Integer> positions = new java.util.HashSet<>();
        java.util.Set<String> titles = new java.util.HashSet<>();
        int correctCount = 0;
        for (QuestionOption option : options) {
            if (option == null || option.position() < 1 || option.position() > options.size()
                    || option.title() == null || option.title().isBlank()) {
                return false;
            }
            String key = MainApp.util.Normalization.normalizeTitleForDuplicate(option.title());
            if (key.isEmpty() || !positions.add(option.position()) || !titles.add(key)) {
                return false;
            }
            if (option.position() == question.correctPosition()) {
                correctCount++;
            }
        }
        return correctCount == 1;
    }

    public static boolean validateQuestionShape(Question question) {
        return validateQuestionShape(question, DEFAULT_OPTION_COUNT);
    }

    /** Server-side answer check by option position. */
    public static boolean isCorrectAnswer(Question question, int position) {
        return question != null && validateQuestionShape(question)
                && question.isCorrectPosition(position);
    }

    public static int normalizeOptionCount(int requested) {
        return DEFAULT_OPTION_COUNT;
    }
}
