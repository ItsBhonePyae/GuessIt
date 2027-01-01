package MainApp.service;

import MainApp.api.ApiException;
import MainApp.api.ItunesClient;
import MainApp.api.ItunesTrack;
import MainApp.dao.ContentProfileDao;
import MainApp.dao.ContentRelationDao;
import MainApp.dao.ContentTagDao;
import MainApp.dao.EnrichmentContentDao;
import MainApp.dao.EnrichmentSchema;
import MainApp.dao.ExternalIdDao;
import MainApp.dao.QuestionCacheDao;
import MainApp.dao.SyncJobDao;
import MainApp.genius.GeniusClient;
import MainApp.genius.GeniusConfig;
import MainApp.genius.GeniusSong;
import MainApp.model.ContentInfo;
import MainApp.model.ContentProfile;
import MainApp.question.ProviderException;
import MainApp.tmdb.TmdbClient;
import MainApp.tmdb.TmdbMovie;
import MainApp.tmdb.TmdbMovieEnrichment;
import MainApp.util.AssetTypes;
import MainApp.util.DBUtil;
import MainApp.util.Normalization;
import MainApp.wikidata.WikidataCelebrity;
import MainApp.wikidata.WikidataClient;
import MainApp.wikidata.WikidataPerson;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Content acquisition and enrichment workflow from the guide: search results
 * are confirmed by the admin, full provider metadata is fetched outside any
 * database transaction, normalized, deduplicated and saved, and a confirmed
 * provider identity is linked for multiple-choice eligibility.
 *
 * <p>Admin save/backfill jobs also build live provider questions and store them
 * in the persistent content-scoped question cache. Gameplay only reads those
 * stored rows and never calls a provider.</p>
 */
public final class ContentImportService {

    public static final String PROVIDER_TMDB = "tmdb";
    public static final String PROVIDER_GENIUS = "genius";
    public static final String PROVIDER_ITUNES = "itunes";
    public static final String PROVIDER_WIKIDATA = "wikidata";

    public static final String JOB_ENRICH = "enrich";
    public static final String JOB_BACKFILL_ENRICH = "backfill_enrich";
    public static final String JOB_BUILD_QUESTION_CACHE = "build_question_cache";
    public static final String JOB_REFRESH_CONTENT = "refresh_content";

    private static final String RELATION_RELATED = "related_to";

    private ContentImportService() {
    }

    public record ImportResult(int contentId, boolean created, String contentType,
                               int candidatesImported) {
    }

    private record SaveResult(int contentId, boolean created) {
    }

    // ------------------------------------------------------------------
    // Search wrappers (admin/import UI calls these outside gameplay)
    // ------------------------------------------------------------------

    public static List<TmdbMovie> searchMovies(String query) throws IOException {
        return TmdbClient.search(query);
    }

    public static List<GeniusSong> searchSongs(String query) throws IOException {
        return GeniusClient.search(query);
    }

    public static List<WikidataCelebrity> searchCelebrities(String query) throws IOException {
        return WikidataClient.search(query);
    }

    public static String providerForType(String contentType) {
        return switch (AssetTypes.normalize(contentType)) {
            case AssetTypes.SONG -> PROVIDER_GENIUS;
            case AssetTypes.CELEBRITY -> PROVIDER_WIKIDATA;
            default -> PROVIDER_TMDB;
        };
    }

    // ------------------------------------------------------------------
    // Pure identity/dedupe helpers (unit-testable)
    // ------------------------------------------------------------------

    /** Movie duplicate rule: normalized title plus release year (year required). */
    public static boolean sameMovieIdentity(String titleA, Integer yearA,
                                            String titleB, Integer yearB) {
        if (yearA == null || yearB == null || yearA <= 0 || yearB <= 0) {
            return false;
        }
        String a = Normalization.normalizeTitle(titleA);
        String b = Normalization.normalizeTitle(titleB);
        return !a.isEmpty() && a.equals(b) && yearA.intValue() == yearB.intValue();
    }

    /** Song duplicate rule: normalized title plus normalized primary artist. */
    public static boolean sameSongIdentity(String titleA, String artistA,
                                           String titleB, String artistB) {
        String titleKeyA = Normalization.normalizeTitle(titleA);
        String titleKeyB = Normalization.normalizeTitle(titleB);
        String artistKeyA = Normalization.normalizeName(artistA);
        String artistKeyB = Normalization.normalizeName(artistB);
        return !titleKeyA.isEmpty() && titleKeyA.equals(titleKeyB)
                && !artistKeyA.isEmpty() && artistKeyA.equals(artistKeyB);
    }

    // ------------------------------------------------------------------
    // Confirmed-content import
    // ------------------------------------------------------------------

    /**
     * Fetches full metadata for one admin-confirmed TMDB movie, normalizes and
     * saves it with its confirmed TMDB identity as a playable/eligible record.
     */
    public static ImportResult importMovie(int tmdbId, String category, String posterFile,
                                           boolean questionEligible)
            throws IOException, SQLException {
        if (tmdbId <= 0) {
            throw new IllegalArgumentException("A valid TMDB movie id is required.");
        }
        // External calls happen before any database transaction.
        TmdbMovieEnrichment enrichment = TmdbClient.enrichment(tmdbId);
        MetadataNormalizer.NormalizedMetadata meta = MetadataNormalizer.fromTmdb(enrichment);
        SaveResult saved = upsertConfirmedMovie(enrichment, meta, category, posterFile,
                questionEligible);
        linkEntityRelationsFromTags(saved.contentId(), AssetTypes.MOVIE);
        return new ImportResult(saved.contentId(), saved.created(), AssetTypes.MOVIE, 0);
    }

    /**
     * Fetches full Genius details and optional iTunes metadata for a confirmed
     * song. iTunes is optional and never discards Genius metadata.
     */
    public static ImportResult importSong(GeniusSong selected, String genreFallback,
                                          String category, String posterFile,
                                          boolean questionEligible)
            throws IOException, SQLException {
        if (selected == null || selected.id() <= 0 || safe(selected.title()).isEmpty()) {
            throw new IllegalArgumentException("A confirmed Genius song is required.");
        }
        GeniusSong full = selected;
        if (GeniusClient.configured()) {
            GeniusSong details = GeniusClient.details(selected.id());
            if (details != null && !safe(details.title()).isEmpty()) {
                full = details;
            }
        }
        ItunesTrack track = null;
        try {
            track = ItunesClient.findBestMatch(full.title(), full.artist(), 5);
        } catch (IOException ignored) {
            // iTunes genre/album metadata is optional enrichment.
        }
        MetadataNormalizer.NormalizedMetadata meta =
                MetadataNormalizer.fromSong(full, track, genreFallback);
        SaveResult saved = upsertConfirmedSong(full, track, meta, category, posterFile,
                questionEligible);
        linkEntityRelationsFromTags(saved.contentId(), AssetTypes.SONG);
        return new ImportResult(saved.contentId(), saved.created(), AssetTypes.SONG, 0);
    }

    /** Fetches Wikidata person details for a confirmed celebrity and saves it. */
    public static ImportResult importCelebrity(WikidataCelebrity selected, String category,
                                               String posterFile, boolean questionEligible)
            throws IOException, SQLException {
        if (selected == null || safe(selected.id()).isEmpty()) {
            throw new IllegalArgumentException("A confirmed Wikidata item is required.");
        }
        WikidataPerson person = WikidataClient.personDetails(selected.id());
        MetadataNormalizer.NormalizedMetadata meta =
                MetadataNormalizer.fromWikidata(person, selected.name());
        SaveResult saved = upsertConfirmedCelebrity(selected.id(), meta, category, posterFile,
                questionEligible);
        return new ImportResult(saved.contentId(), saved.created(), AssetTypes.CELEBRITY, 0);
    }

    // ------------------------------------------------------------------
    // Asset-save hook
    // ------------------------------------------------------------------

    /**
     * Called after the admin console inserts, updates or restores an asset.
     * Records the admin-confirmed provider identity when a search result was
     * explicitly picked and queues background enrichment. A record without a
     * confirmed provider ID is marked ineligible for multiple choice.
     */
    public static void afterAssetSaved(int contentId, String contentType, Object selection) {
        if (contentId <= 0) {
            return;
        }
        String type = AssetTypes.normalize(contentType);
        boolean gameContent = AssetTypes.MOVIE.equals(type) || AssetTypes.SONG.equals(type)
                || AssetTypes.CELEBRITY.equals(type);
        if (!gameContent) {
            return;
        }
        boolean registered = registerProviderSelection(contentId, type, selection);
        boolean manual = false;
        try {
            manual = QuestionCacheDao.hasManualDistractors(contentId);
        } catch (SQLException ignored) {
            // Fall back to provider eligibility when the manual lookup fails.
        }
        boolean eligible = manual || registered;
        if (!eligible) {
            try {
                eligible = hasConfirmedProvider(contentId, type);
            } catch (SQLException ignored) {
                // Keep the previous eligibility flag when the lookup fails.
                eligible = true;
            }
        }
        try {
            EnrichmentContentDao.setQuestionEligible(contentId, eligible);
        } catch (SQLException ignored) {
            // Best effort; gameplay queries also require the provider ID row.
        }
        try {
            boolean hasProvider = false;
            try {
                hasProvider = hasConfirmedProvider(contentId, type);
            } catch (SQLException ignored) {
                hasProvider = registered;
            }
            // Manual distractors need no provider search. Provider enrichment
            // is only queued when a confirmed provider identity exists.
            if (hasProvider) {
                enqueue(contentId, providerForType(type), JOB_ENRICH);
            }
            if (manual || eligible) {
                enqueue(contentId, providerForType(type), JOB_BUILD_QUESTION_CACHE);
            }
        } catch (Exception ignored) {
            // Background queue is best effort.
        }
    }

    /**
     * Called after an admin edits an existing asset that really changed.
     * Registers a newly picked provider identity, recalculates eligibility and
     * queues one explicit refresh job. The refresh job re-runs provider
     * enrichment/tag regeneration first and then replaces the stored question
     * cache for the same content row. Bound rounds keep their old cache row.
     */
    public static void afterAssetEdited(int contentId, String contentType, Object selection) {
        if (contentId <= 0) {
            return;
        }
        String type = AssetTypes.normalize(contentType);
        if (!isGameType(type)) {
            return;
        }
        boolean registered = registerProviderSelection(contentId, type, selection);
        boolean manual = false;
        try {
            manual = QuestionCacheDao.hasManualDistractors(contentId);
        } catch (SQLException ignored) {
            // Fall back to provider eligibility when the manual lookup fails.
        }
        boolean eligible = manual || registered;
        if (!eligible) {
            try {
                eligible = hasConfirmedProvider(contentId, type);
            } catch (SQLException ignored) {
                eligible = true;
            }
        }
        try {
            EnrichmentContentDao.setQuestionEligible(contentId, eligible);
        } catch (SQLException ignored) {
            // Best effort; refresh resolves/link eligibility again.
        }
        try {
            SyncJobDao.enqueuePending(contentId, providerForType(type),
                    JOB_REFRESH_CONTENT);
        } catch (Exception ignored) {
            // Background queue is best effort.
        }
    }

    private static boolean registerProviderSelection(int contentId, String type,
                                                      Object selection) {
        try {
            if (selection instanceof TmdbMovie movie && AssetTypes.MOVIE.equals(type)) {
                registerMovieSelection(contentId, movie);
                return true;
            }
            if (selection instanceof GeniusSong song && AssetTypes.SONG.equals(type)) {
                registerSongSelection(contentId, song);
                return true;
            }
            if (selection instanceof WikidataCelebrity celebrity
                    && AssetTypes.CELEBRITY.equals(type)) {
                registerCelebritySelection(contentId, celebrity);
                return true;
            }
        } catch (Exception ignored) {
            // Provider identity link is best effort; eligibility below checks it.
        }
        return false;
    }

    /**
     * Queues question-cache generation for an enabled/restored eligible asset
     * when it has no non-deleted cache rows yet.
     */
    public static void ensureQuestionCacheForContent(int contentId) {
        try {
            ContentInfo info = EnrichmentContentDao.findInfo(contentId);
            if (info == null) {
                return;
            }
            boolean manual = QuestionCacheDao.hasManualDistractors(contentId);
            if (!info.questionEligible() && !manual) {
                return;
            }
            String type = AssetTypes.normalize(info.contentType());
            if (!isGameType(type) || (!manual && !hasConfirmedProvider(contentId, type))) {
                return;
            }
            if (QuestionCacheDao.countUndeletedForContent(contentId) > 0) {
                return;
            }
            if (!SyncJobDao.hasActiveJob(contentId, JOB_BUILD_QUESTION_CACHE)) {
                enqueue(contentId, providerForType(type), JOB_BUILD_QUESTION_CACHE);
            }
        } catch (Exception ignored) {
            // Cache generation is background work; gameplay simply waits for rows.
        }
    }

    private static boolean isGameType(String type) {
        return AssetTypes.MOVIE.equals(type) || AssetTypes.SONG.equals(type)
                || AssetTypes.CELEBRITY.equals(type);
    }

    /** True when the record already has a confirmed provider ID for its type. */
    private static boolean hasConfirmedProvider(int contentId, String type)
            throws SQLException {
        return switch (AssetTypes.normalize(type)) {
            case AssetTypes.MOVIE -> !safe(ExternalIdDao.findValue(contentId, PROVIDER_TMDB)).isEmpty();
            case AssetTypes.SONG -> !safe(ExternalIdDao.findValue(contentId, PROVIDER_ITUNES)).isEmpty()
                    || !safe(ExternalIdDao.findValue(contentId, PROVIDER_GENIUS)).isEmpty();
            case AssetTypes.CELEBRITY ->
                    !safe(ExternalIdDao.findValue(contentId, PROVIDER_WIKIDATA)).isEmpty();
            default -> false;
        };
    }

    /**
     * Startup cleanup for persistent question caches: deletes duplicate active
     * variants, resets cache-build jobs interrupted by a previous process, and
     * lets the normal backfill re-queue assets whose cache build failed or left
     * no active rows.
     *
     * @return number of duplicate cache rows cleaned
     */
    public static int cleanupQuestionCacheState() {
        int cleaned = 0;
        try {
            cleaned = QuestionCacheDao.deduplicateActiveVariants();
        } catch (Exception ignored) {
            // Next startup retries.
        }
        try {
            SyncJobDao.resetInterruptedJobs(JOB_BUILD_QUESTION_CACHE);
        } catch (Exception ignored) {
            // Normal stale-job reset remains as a fallback.
        }
        try {
            SyncJobDao.resetInterruptedJobs(JOB_REFRESH_CONTENT);
        } catch (Exception ignored) {
            // Normal stale-job reset remains as a fallback.
        }
        try {
            SyncJobDao.deleteFailedJobs(JOB_BUILD_QUESTION_CACHE);
        } catch (Exception ignored) {
            // The per-content backfill branch also clears failed rows.
        }
        return cleaned;
    }

    /**
     * Queues a one-time enrichment backfill for active game assets that were
     * saved before the enrichment pipeline existed. The same content rows are
     * updated in place (scenes, hints, poster, title and category are kept);
     * only provider metadata, genres, tags, relations and confirmed provider
     * identities are added. No question candidates are pre-generated.
     *
     * @return number of jobs queued
     */
    public static int enqueueExistingAssetBackfill() {
        List<ContentInfo> targets;
        try {
            targets = EnrichmentContentDao.listActiveGameContent();
        } catch (SQLException e) {
            return 0;
        }
        int queued = 0;
        for (ContentInfo info : targets) {
            if (info == null) {
                continue;
            }
            try {
                int contentId = info.contentId();
                boolean manual = QuestionCacheDao.hasManualDistractors(contentId);
                if (manual) {
                    // Manual question mode never waits for provider enrichment
                    // and must not be overwritten by provider cache generation.
                    if (!info.questionEligible()) {
                        EnrichmentContentDao.setQuestionEligible(contentId, true);
                    }
                    if (QuestionCacheDao.countUndeletedForContent(contentId) == 0
                            && !SyncJobDao.hasActiveJob(contentId, JOB_BUILD_QUESTION_CACHE)) {
                        SyncJobDao.deleteFailedJobs(contentId, JOB_BUILD_QUESTION_CACHE);
                        enqueue(contentId, providerForType(info.contentType()),
                                JOB_BUILD_QUESTION_CACHE);
                        queued++;
                    }
                    continue;
                }
                boolean activeEnrich =
                        SyncJobDao.hasActiveJob(contentId, JOB_ENRICH)
                        || SyncJobDao.hasActiveJob(contentId, JOB_BACKFILL_ENRICH);
                boolean completedEnrich =
                        SyncJobDao.hasCompletedJob(contentId, JOB_ENRICH)
                        || SyncJobDao.hasCompletedJob(contentId, JOB_BACKFILL_ENRICH);
                boolean hasProvider = hasConfirmedProvider(contentId, info.contentType());
                // Failed jobs and rows whose earlier backfill completed
                // without linking a confirmed identity stay retryable.
                if (!activeEnrich && (!completedEnrich || !hasProvider)) {
                    enqueue(contentId, providerForType(info.contentType()),
                            JOB_BACKFILL_ENRICH);
                    queued++;
                    continue;
                }
                if (!hasProvider) {
                    continue;
                }
                if (!activeEnrich
                        && QuestionCacheDao.countUndeletedForContent(contentId) == 0
                        && !SyncJobDao.hasActiveJob(contentId, JOB_BUILD_QUESTION_CACHE)) {
                    // Failed or interrupted builds leave no active cache rows;
                    // clear terminal failures so the fresh job is the only one.
                    SyncJobDao.deleteFailedJobs(contentId, JOB_BUILD_QUESTION_CACHE);
                    enqueue(contentId, providerForType(info.contentType()),
                            JOB_BUILD_QUESTION_CACHE);
                    queued++;
                }
            } catch (Exception ignored) {
                // One bad row must not stop the backfill.
            }
        }
        return queued;
    }

    public static void registerMovieSelection(int contentId, TmdbMovie movie)
            throws SQLException {
        if (contentId <= 0 || movie == null || movie.id() <= 0) {
            return;
        }
        MetadataNormalizer.NormalizedMetadata meta = MetadataNormalizer.fromTmdb(
                new TmdbMovieEnrichment(movie, List.of(), List.of(), List.of(), List.of(),
                        List.of(), List.of(), List.of()));
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                ExternalIdDao.link(c, contentId, PROVIDER_TMDB, String.valueOf(movie.id()),
                        tmdbUrl(movie.id()));
                EnrichmentContentDao.fillTmdbId(c, contentId, movie.id());
                EnrichmentContentDao.fillMetadata(c, contentId, meta.releaseYear(), meta.overview());
                EnrichmentContentDao.linkGenres(c, contentId, AssetTypes.MOVIE, meta.genres());
                ContentTagDao.replaceTags(c, contentId, AssetTypes.MOVIE, meta.tags());
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public static void registerSongSelection(int contentId, GeniusSong song)
            throws SQLException {
        if (contentId <= 0 || song == null || song.id() <= 0) {
            return;
        }
        MetadataNormalizer.NormalizedMetadata meta =
                MetadataNormalizer.fromSong(song, null, null);
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                ExternalIdDao.link(c, contentId, PROVIDER_GENIUS, String.valueOf(song.id()),
                        geniusUrl(song));
                EnrichmentContentDao.fillMetadata(c, contentId, meta.releaseYear(), meta.overview());
                ContentTagDao.replaceTags(c, contentId, AssetTypes.SONG, meta.tags());
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    public static void registerCelebritySelection(int contentId, WikidataCelebrity celebrity)
            throws SQLException {
        if (contentId <= 0 || celebrity == null || safe(celebrity.id()).isEmpty()) {
            return;
        }
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            ExternalIdDao.link(c, contentId, PROVIDER_WIKIDATA, celebrity.id(),
                    wikidataUrl(celebrity.id()));
            if (!safe(celebrity.description()).isEmpty()) {
                EnrichmentContentDao.fillMetadata(c, contentId, null, celebrity.description());
            }
        }
    }

    // ------------------------------------------------------------------
    // Background enrichment job handlers
    // ------------------------------------------------------------------

    /**
     * Enriches one existing content row from its linked provider. Performs
     * provider calls first, then one short transaction for related writes.
     */
    public static void enrichContent(int contentId, String provider)
            throws IOException, SQLException {
        enrichContentInternal(contentId, provider, false, true);
    }

    /**
     * Backfill variant for assets saved before the enrichment tables existed:
     * resolves a missing provider identity by exact title match, updates the
     * same content row in place and skips candidate-row imports.
     */
    public static void backfillEnrichContent(int contentId, String provider)
            throws IOException, SQLException {
        enrichContentInternal(contentId, provider, true, true);
    }

    /**
     * Explicit edit refresh job handler: re-runs provider enrichment/tag
     * regeneration (resolving an identity from the edited title when none is
     * linked yet) and then rebuilds and replaces the stored question cache for
     * this content row even when an active cache row already exists.
     */
    public static void refreshContentAfterEdit(int contentId, String provider)
            throws Exception {
        ContentInfo info = EnrichmentContentDao.findInfo(contentId);
        if (info == null) {
            return;
        }
        String type = AssetTypes.normalize(info.contentType());
        if (!isGameType(type)) {
            return;
        }
        boolean manual = QuestionCacheDao.hasManualDistractors(contentId);
        if (manual) {
            // Manual question mode never depends on provider availability. A
            // linked provider is refreshed best effort, then the manual cache
            // is always rebuilt from the edited title and distractors.
            if (hasConfirmedProvider(contentId, type)) {
                try {
                    enrichContentInternal(contentId, provider, false, false);
                } catch (Exception ignored) {
                    // Keep manual gameplay fresh even while the provider is down.
                }
            }
            ContentInfo refreshed = EnrichmentContentDao.findInfo(contentId);
            if (refreshed != null && !refreshed.questionEligible()) {
                EnrichmentContentDao.setQuestionEligible(contentId, true);
            }
            QuestionService.generateManualForContent(contentId);
            return;
        }
        boolean hasProvider = hasConfirmedProvider(contentId, type);
        if (hasProvider) {
            enrichContentInternal(contentId, provider, false, false);
        } else {
            // Try to recover a missing provider identity from the edited title.
            enrichContentInternal(contentId, provider, true, false);
        }
        ContentInfo refreshed = EnrichmentContentDao.findInfo(contentId);
        if (refreshed == null) {
            return;
        }
        if (hasConfirmedProvider(contentId, type)) {
            if (!refreshed.questionEligible()) {
                EnrichmentContentDao.setQuestionEligible(contentId, true);
            }
            QuestionService.generateForContent(contentId);
        } else if (QuestionCacheDao.hasManualDistractors(contentId)) {
            if (!refreshed.questionEligible()) {
                EnrichmentContentDao.setQuestionEligible(contentId, true);
            }
            QuestionService.generateManualForContent(contentId);
        }
    }

    private static void enrichContentInternal(int contentId, String provider,
                                              boolean allowResolve,
                                              boolean queueCacheIfMissing)
            throws IOException, SQLException {
        ContentInfo info = EnrichmentContentDao.findInfo(contentId);
        if (info == null) {
            return;
        }
        String type = AssetTypes.normalize(info.contentType());
        boolean manual = QuestionCacheDao.hasManualDistractors(contentId);
        if (manual && !hasConfirmedProvider(contentId, type)) {
            // Manual question mode needs no provider identity: keep the asset
            // eligible and make sure its manual cache is built.
            if (!info.questionEligible()) {
                EnrichmentContentDao.setQuestionEligible(contentId, true);
            }
            if (queueCacheIfMissing) {
                enqueueQuestionCacheIfMissing(contentId, type);
            }
            return;
        }
        switch (type) {
            case AssetTypes.MOVIE -> enrichMovie(info, allowResolve);
            case AssetTypes.SONG -> enrichSong(info, allowResolve);
            case AssetTypes.CELEBRITY -> enrichCelebrity(info, allowResolve);
            default -> {
                return;
            }
        }
        // Once enrichment/relation storage finishes, make sure the admin-side
        // question cache exists for this enabled, eligible asset.
        if (manual) {
            EnrichmentContentDao.setQuestionEligible(contentId, true);
            if (queueCacheIfMissing) {
                enqueueQuestionCacheIfMissing(contentId, type);
            }
        } else if (hasConfirmedProvider(contentId, type)) {
            EnrichmentContentDao.setQuestionEligible(contentId, true);
            if (queueCacheIfMissing) {
                enqueueQuestionCacheIfMissing(contentId, type);
            }
        }
    }

    /**
     * Admin-side job handler: runs live provider searches for one content row
     * and persists its reusable question variants and six options. Content in
     * manual distractor mode builds its cache from the five admin-entered
     * wrong answers instead and never calls a provider.
     */
    public static void buildQuestionCacheContent(int contentId) throws Exception {
        ContentInfo info = EnrichmentContentDao.findInfo(contentId);
        if (info == null) {
            return;
        }
        String type = AssetTypes.normalize(info.contentType());
        if (!isGameType(type)) {
            return;
        }
        if (QuestionCacheDao.hasManualDistractors(contentId)) {
            if (!info.questionEligible()) {
                EnrichmentContentDao.setQuestionEligible(contentId, true);
            }
            QuestionService.generateManualForContent(contentId);
            return;
        }
        if (!info.questionEligible() || !hasConfirmedProvider(contentId, type)) {
            return;
        }
        QuestionService.generateForContent(contentId);
    }

    private static void enqueueQuestionCacheIfMissing(int contentId, String type) {
        try {
            boolean manual = QuestionCacheDao.hasManualDistractors(contentId);
            if (!isGameType(type)
                    || (!manual && !hasConfirmedProvider(contentId, type))
                    || QuestionCacheDao.countUndeletedForContent(contentId) > 0
                    || SyncJobDao.hasActiveJob(contentId, JOB_BUILD_QUESTION_CACHE)) {
                return;
            }
            enqueue(contentId, providerForType(type), JOB_BUILD_QUESTION_CACHE);
        } catch (Exception ignored) {
            // The next backfill/save can retry.
        }
    }

    private static void enrichMovie(ContentInfo info, boolean allowResolve)
            throws IOException, SQLException {
        int contentId = info.contentId();
        int tmdbId = parsePositiveInt(ExternalIdDao.findValue(contentId, PROVIDER_TMDB));
        if (tmdbId <= 0) {
            tmdbId = info.tmdbId();
        }
        if (tmdbId <= 0 && allowResolve) {
            TmdbMovie match = findTmdbMatch(info);
            if (match != null) {
                tmdbId = match.id();
            }
        }
        if (tmdbId <= 0) {
            if (allowResolve) {
                // No exact provider match: an admin must pick the right match
                // before this row can be used for multiple choice.
                EnrichmentContentDao.setQuestionEligible(contentId, false);
                return;
            }
            throw new IllegalArgumentException("No TMDB id is linked to content #" + contentId);
        }
        TmdbMovieEnrichment enrichment = TmdbClient.enrichment(tmdbId);
        MetadataNormalizer.NormalizedMetadata meta = MetadataNormalizer.fromTmdb(enrichment);
        applyMovieMetadata(contentId, enrichment.movie(), meta);
        linkEntityRelationsFromTags(contentId, AssetTypes.MOVIE);
    }

    private static void enrichSong(ContentInfo info, boolean allowResolve)
            throws IOException, SQLException {
        int contentId = info.contentId();
        ContentProfile profile = ContentProfileDao.loadProfile(contentId);
        String artist = firstArtistTag(profile);
        GeniusSong song = null;
        String geniusId = ExternalIdDao.findValue(contentId, PROVIDER_GENIUS);
        int gid = parsePositiveInt(geniusId);
        if (gid > 0 && GeniusClient.configured()) {
            GeniusSong details = GeniusClient.details(gid);
            if (details != null && !safe(details.title()).isEmpty()) {
                song = details;
            }
        }
        if (song == null && gid <= 0 && allowResolve) {
            song = findGeniusMatch(info, artist);
        }
        String title = song != null && !safe(song.title()).isEmpty() ? song.title() : info.title();
        String searchArtist = song != null && !safe(song.artist()).isEmpty()
                ? song.artist() : artist;
        ItunesTrack track = null;
        String itunesId = ExternalIdDao.findValue(contentId, PROVIDER_ITUNES);
        try {
            int tid = parsePositiveInt(itunesId);
            if (tid > 0) {
                track = ItunesClient.lookupTrack(tid);
            }
            if (track == null && !safe(title).isEmpty()) {
                track = ItunesClient.findBestMatch(title, searchArtist, 5);
            }
        } catch (IOException ignored) {
            // Genius metadata is enough; iTunes stays optional.
        }
        String genreFallback = firstGenreFromProfile(profile);
        MetadataNormalizer.NormalizedMetadata meta =
                (song != null || track != null)
                        ? MetadataNormalizer.fromSong(song, track, genreFallback)
                        : null;
        if (meta != null) {
            applySongMetadata(contentId, song, track, meta);
        }
        if (allowResolve && !hasConfirmedProvider(contentId, AssetTypes.SONG)) {
            // No provider identity could be resolved: admin must confirm one.
            EnrichmentContentDao.setQuestionEligible(contentId, false);
        }
        linkEntityRelationsFromTags(contentId, AssetTypes.SONG);
    }

    private static void enrichCelebrity(ContentInfo info, boolean allowResolve)
            throws IOException, SQLException {
        int contentId = info.contentId();
        String qid = ExternalIdDao.findValue(contentId, PROVIDER_WIKIDATA);
        WikidataPerson person = null;
        if (safe(qid).isEmpty() && allowResolve) {
            // Assets imported before content_external_id existed carry the
            // admin-confirmed Wikidata id in their downloaded poster name.
            String posterQid = posterWikidataId(info.posterFile());
            if (!posterQid.isEmpty()
                    && providerIdAvailable(contentId, PROVIDER_WIKIDATA, posterQid)) {
                WikidataPerson candidate = WikidataClient.personDetails(posterQid);
                if (celebrityNameMatches(info.title(), candidate.label())) {
                    qid = posterQid;
                    person = candidate;
                }
            }
            if (safe(qid).isEmpty()) {
                WikidataCelebrity match = findWikidataMatch(info);
                if (match != null) {
                    qid = match.id();
                }
            }
        }
        if (safe(qid).isEmpty()) {
            if (allowResolve) {
                // No confirmed provider: an admin must pick the right match
                // before this row can be used for multiple choice.
                EnrichmentContentDao.setQuestionEligible(contentId, false);
                return;
            }
            throw new IllegalArgumentException("No Wikidata id is linked to content #" + contentId);
        }
        if (person == null) {
            person = WikidataClient.personDetails(qid);
        }
        MetadataNormalizer.NormalizedMetadata meta =
                MetadataNormalizer.fromWikidata(person, info.title());
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                EnrichmentContentDao.fillMetadata(c, contentId, null, meta.overview());
                ExternalIdDao.link(c, contentId, PROVIDER_WIKIDATA, person.id(),
                        wikidataUrl(person.id()));
                ContentTagDao.replaceTags(c, contentId, AssetTypes.CELEBRITY, meta.tags());
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    // ------------------------------------------------------------------
    // Provider identity resolution for backfill (exact, unambiguous matches)
    // ------------------------------------------------------------------

    private static TmdbMovie findTmdbMatch(ContentInfo info)
            throws IOException, SQLException {
        if (!TmdbClient.configured() || safe(info.title()).isEmpty()) {
            return null;
        }
        List<TmdbMovie> results = TmdbClient.search(info.title());
        TmdbMovie match = matchMovieCandidate(info.title(), info.releaseYear(), results);
        if (match == null || !providerIdAvailable(info.contentId(), PROVIDER_TMDB,
                String.valueOf(match.id()))) {
            return null;
        }
        return match;
    }

    /** Exact normalized title (plus release year when known) match for backfill. */
    public static TmdbMovie matchMovieCandidate(String title, Integer releaseYear,
                                                List<TmdbMovie> results) {
        String wanted = Normalization.normalizeTitle(title);
        if (wanted.isEmpty() || results == null) {
            return null;
        }
        List<TmdbMovie> exactTitle = new ArrayList<>();
        for (TmdbMovie movie : results) {
            if (movie != null && movie.id() > 0
                    && wanted.equals(Normalization.normalizeTitle(movie.title()))) {
                exactTitle.add(movie);
            }
        }
        if (exactTitle.isEmpty()) {
            return null;
        }
        if (releaseYear != null && releaseYear > 0) {
            TmdbMovie found = null;
            for (TmdbMovie movie : exactTitle) {
                if (movie.year() == releaseYear) {
                    if (found != null) {
                        return null; // Ambiguous same-title same-year results.
                    }
                    found = movie;
                }
            }
            return found;
        }
        return exactTitle.size() == 1 ? exactTitle.get(0) : null;
    }

    private static GeniusSong findGeniusMatch(ContentInfo info, String artistHint)
            throws IOException, SQLException {
        if (!GeniusClient.configured() || safe(info.title()).isEmpty()) {
            return null;
        }
        String title = safe(info.title()).trim();
        String artist = safe(artistHint).trim();
        String query = artist.isEmpty() ? title : artist + " " + title;
        List<GeniusSong> results = GeniusClient.search(query);
        GeniusSong match = matchSongCandidate(title, artist, results);
        if (match == null || !providerIdAvailable(info.contentId(), PROVIDER_GENIUS,
                String.valueOf(match.id()))) {
            return null;
        }
        return match;
    }

    /** Exact title (and artist when known) match for song backfill. */
    public static GeniusSong matchSongCandidate(String title, String artist,
                                                List<GeniusSong> results) {
        String wantedTitle = Normalization.normalizeTitle(title);
        if (wantedTitle.isEmpty() || results == null) {
            return null;
        }
        String wantedArtist = Normalization.normalizeName(artist);
        List<GeniusSong> titleMatches = new ArrayList<>();
        for (GeniusSong song : results) {
            if (song != null && song.id() > 0
                    && wantedTitle.equals(Normalization.normalizeTitle(song.title()))) {
                titleMatches.add(song);
            }
        }
        if (titleMatches.isEmpty()) {
            return null;
        }
        if (!wantedArtist.isEmpty()) {
            for (GeniusSong song : titleMatches) {
                if (artistMatches(wantedArtist, song.artist())) {
                    return song;
                }
            }
            return null;
        }
        return titleMatches.size() == 1 ? titleMatches.get(0) : null;
    }

    private static boolean artistMatches(String wantedArtist, String candidateArtist) {
        String candidate = Normalization.normalizeName(candidateArtist);
        if (candidate.isEmpty()) {
            return false;
        }
        if (candidate.equals(wantedArtist)) {
            return true;
        }
        String[] parts = candidate.split(
                "\\s*(?:,|&|\\bfeat\\.?\\b|\\bfeaturing\\b|\\bwith\\b|x)\\s*", -1);
        for (String part : parts) {
            if (wantedArtist.equals(Normalization.normalizeName(part))) {
                return true;
            }
        }
        return candidate.contains(wantedArtist) || wantedArtist.contains(candidate);
    }

    private static WikidataCelebrity findWikidataMatch(ContentInfo info)
            throws IOException, SQLException {
        if (safe(info.title()).isEmpty()) {
            return null;
        }
        List<WikidataCelebrity> results = WikidataClient.search(info.title());
        WikidataCelebrity match = matchCelebrityCandidate(info.title(), results);
        if (match == null || !providerIdAvailable(info.contentId(), PROVIDER_WIKIDATA,
                match.id())) {
            return null;
        }
        return match;
    }

    /** Exact normalized name match for celebrity backfill. */
    public static WikidataCelebrity matchCelebrityCandidate(
            String name, List<WikidataCelebrity> results) {
        String wanted = Normalization.normalizeName(name);
        if (wanted.isEmpty() || results == null) {
            return null;
        }
        WikidataCelebrity found = null;
        for (WikidataCelebrity celebrity : results) {
            if (celebrity != null && !safe(celebrity.id()).isEmpty()
                    && wanted.equals(Normalization.normalizeName(celebrity.name()))) {
                if (found != null) {
                    return null; // Ambiguous name: do not attach to the wrong person.
                }
                found = celebrity;
            }
        }
        return found;
    }

    /**
     * Extracts the Wikidata id embedded in a celebrity poster filename, for
     * example {@code .../tom-holland-Q2023710.jpg -> Q2023710}. Downloaded
     * celebrity posters record the admin-confirmed item id this way.
     */
    public static String posterWikidataId(String posterFile) {
        String value = safe(posterFile);
        if (value.isEmpty()) {
            return "";
        }
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        String name = slash >= 0 ? value.substring(slash + 1) : value;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)(?:^|[-_])(q\\d+)$").matcher(name.trim());
        return matcher.find() ? matcher.group(1).toUpperCase(Locale.ROOT) : "";
    }

    /** Verifies a poster-embedded provider id still carries the stored name. */
    public static boolean celebrityNameMatches(String storedName, String providerLabel) {
        String wanted = Normalization.normalizeName(storedName);
        String provided = Normalization.normalizeName(providerLabel);
        return !wanted.isEmpty() && wanted.equals(provided);
    }

    private static boolean providerIdAvailable(int contentId, String provider,
                                               String value) throws SQLException {
        Integer owner = ExternalIdDao.findContentId(provider, value);
        return owner == null || owner == contentId;
    }

    // ------------------------------------------------------------------
    // Confirmed source persistence
    // ------------------------------------------------------------------

    private static SaveResult upsertConfirmedMovie(TmdbMovieEnrichment enrichment,
                                                    MetadataNormalizer.NormalizedMetadata meta,
                                                    String category, String posterFile,
                                                    boolean questionEligible)
            throws SQLException {
        TmdbMovie movie = enrichment.movie();
        int tmdbId = movie.id();
        String title = safe(meta.title()).isEmpty() ? safe(movie.title()) : meta.title();
        if (title.isEmpty()) {
            throw new IllegalArgumentException("TMDB movie has no title.");
        }
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                Integer owner = ExternalIdDao.findContentId(c, PROVIDER_TMDB,
                        String.valueOf(tmdbId));
                Integer duplicate = null;
                if (owner == null) {
                    duplicate = EnrichmentContentDao.findDuplicateMovie(c, title,
                            meta.releaseYear());
                }
                int id;
                boolean created = false;
                if (owner != null) {
                    id = owner;
                    EnrichmentContentDao.fillMetadata(c, id, meta.releaseYear(), meta.overview());
                    EnrichmentContentDao.fillTmdbId(c, id, tmdbId);
                } else if (duplicate != null
                        && canAdoptExternalId(c, duplicate, PROVIDER_TMDB, String.valueOf(tmdbId))) {
                    id = duplicate;
                    EnrichmentContentDao.fillMetadata(c, id, meta.releaseYear(), meta.overview());
                    EnrichmentContentDao.fillTmdbId(c, id, tmdbId);
                    ExternalIdDao.link(c, id, PROVIDER_TMDB, String.valueOf(tmdbId),
                            tmdbUrl(tmdbId));
                } else {
                    id = EnrichmentContentDao.insertCandidate(c,
                            new EnrichmentContentDao.NewContent(AssetTypes.MOVIE, title,
                                    normalizeCategory(category), true, questionEligible,
                                    posterFile, tmdbId, meta.releaseYear(), meta.overview()));
                    created = true;
                }
                ExternalIdDao.link(c, id, PROVIDER_TMDB, String.valueOf(tmdbId),
                        tmdbUrl(tmdbId));
                EnrichmentContentDao.fillTmdbId(c, id, tmdbId);
                EnrichmentContentDao.linkGenres(c, id, AssetTypes.MOVIE, meta.genres());
                ContentTagDao.replaceTags(c, id, AssetTypes.MOVIE, meta.tags());
                if (questionEligible) {
                    EnrichmentContentDao.setQuestionEligible(c, id, true);
                }
                c.commit();
                return new SaveResult(id, created);
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void applyMovieMetadata(int contentId, TmdbMovie movie,
                                           MetadataNormalizer.NormalizedMetadata meta)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                EnrichmentContentDao.fillMetadata(c, contentId, meta.releaseYear(), meta.overview());
                EnrichmentContentDao.fillTmdbId(c, contentId, movie.id());
                ExternalIdDao.link(c, contentId, PROVIDER_TMDB, String.valueOf(movie.id()),
                        tmdbUrl(movie.id()));
                EnrichmentContentDao.linkGenres(c, contentId, AssetTypes.MOVIE, meta.genres());
                ContentTagDao.replaceTags(c, contentId, AssetTypes.MOVIE, meta.tags());
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static SaveResult upsertConfirmedSong(GeniusSong full, ItunesTrack track,
                                                   MetadataNormalizer.NormalizedMetadata meta,
                                                   String category, String posterFile,
                                                   boolean questionEligible) throws SQLException {
        String title = safe(meta.title());
        if (title.isEmpty()) {
            title = safe(full.title());
        }
        if (title.isEmpty()) {
            throw new IllegalArgumentException("Song has no title.");
        }
        String artist = primaryArtist(meta, full);
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                Integer owner = null;
                if (full.id() > 0) {
                    owner = ExternalIdDao.findContentId(c, PROVIDER_GENIUS,
                            String.valueOf(full.id()));
                }
                if (owner == null && track != null && track.trackId() > 0) {
                    owner = ExternalIdDao.findContentId(c, PROVIDER_ITUNES,
                            String.valueOf(track.trackId()));
                }
                Integer duplicate = null;
                if (owner == null) {
                    duplicate = EnrichmentContentDao.findDuplicateSong(c, title, artist);
                    if (duplicate != null && full.id() > 0) {
                        String existingGenius = ExternalIdDao.findValue(c, duplicate,
                                PROVIDER_GENIUS);
                        if (existingGenius != null
                                && !existingGenius.equals(String.valueOf(full.id()))) {
                            duplicate = null; // Do not silently merge two identities.
                        }
                    }
                }
                int id;
                boolean created = false;
                if (owner != null) {
                    id = owner;
                } else if (duplicate != null) {
                    id = duplicate;
                } else {
                    id = EnrichmentContentDao.insertCandidate(c,
                            new EnrichmentContentDao.NewContent(AssetTypes.SONG, title,
                                    normalizeCategory(category), true, questionEligible,
                                    posterFile, 0, meta.releaseYear(), meta.overview()));
                    created = true;
                }
                EnrichmentContentDao.fillMetadata(c, id, meta.releaseYear(), meta.overview());
                if (full.id() > 0) {
                    ExternalIdDao.link(c, id, PROVIDER_GENIUS, String.valueOf(full.id()),
                            geniusUrl(full));
                }
                if (track != null && track.trackId() > 0) {
                    ExternalIdDao.link(c, id, PROVIDER_ITUNES, String.valueOf(track.trackId()),
                            itunesUrl(track.trackId()));
                }
                EnrichmentContentDao.linkGenres(c, id, AssetTypes.SONG, meta.genres());
                ContentTagDao.replaceTags(c, id, AssetTypes.SONG, meta.tags());
                if (questionEligible) {
                    EnrichmentContentDao.setQuestionEligible(c, id, true);
                }
                c.commit();
                return new SaveResult(id, created);
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static void applySongMetadata(int contentId, GeniusSong song, ItunesTrack track,
                                          MetadataNormalizer.NormalizedMetadata meta)
            throws SQLException {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                EnrichmentContentDao.fillMetadata(c, contentId, meta.releaseYear(), meta.overview());
                if (song != null && song.id() > 0) {
                    ExternalIdDao.link(c, contentId, PROVIDER_GENIUS, String.valueOf(song.id()),
                            geniusUrl(song));
                }
                if (track != null && track.trackId() > 0) {
                    ExternalIdDao.link(c, contentId, PROVIDER_ITUNES,
                            String.valueOf(track.trackId()), itunesUrl(track.trackId()));
                }
                EnrichmentContentDao.linkGenres(c, contentId, AssetTypes.SONG, meta.genres());
                ContentTagDao.replaceTags(c, contentId, AssetTypes.SONG, meta.tags());
                c.commit();
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static SaveResult upsertConfirmedCelebrity(String qid,
                                                        MetadataNormalizer.NormalizedMetadata meta,
                                                        String category, String posterFile,
                                                        boolean questionEligible)
            throws SQLException {
        String external = safe(qid).toUpperCase(Locale.ROOT);
        String title = safe(meta.title());
        if (title.isEmpty()) {
            title = external;
        }
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            c.setAutoCommit(false);
            try {
                Integer owner = ExternalIdDao.findContentId(c, PROVIDER_WIKIDATA, external);
                int id;
                boolean created = false;
                if (owner != null) {
                    id = owner;
                } else {
                    id = EnrichmentContentDao.insertCandidate(c,
                            new EnrichmentContentDao.NewContent(AssetTypes.CELEBRITY, title,
                                    normalizeCategory(category), true, questionEligible,
                                    posterFile, 0, null, meta.overview()));
                    created = true;
                }
                EnrichmentContentDao.fillMetadata(c, id, null, meta.overview());
                ExternalIdDao.link(c, id, PROVIDER_WIKIDATA, external, wikidataUrl(external));
                ContentTagDao.replaceTags(c, id, AssetTypes.CELEBRITY, meta.tags());
                if (questionEligible) {
                    EnrichmentContentDao.setQuestionEligible(c, id, true);
                }
                c.commit();
                return new SaveResult(id, created);
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private static boolean canAdoptExternalId(Connection c, int contentId, String provider,
                                              String value) throws SQLException {
        String existing = ExternalIdDao.findValue(c, contentId, provider);
        return existing == null || existing.equals(value);
    }

    // ------------------------------------------------------------------
    // Relationship helpers (movie/song -> existing celebrity content)
    // ------------------------------------------------------------------

    private static void linkEntityRelationsFromTags(int contentId, String contentType) {
        try (Connection c = DBUtil.getConnection()) {
            EnrichmentSchema.ensure(c);
            Map<String, Set<String>> tags = ContentTagDao.mapForContent(c, contentId);
            Set<String> characteristics = tags.getOrDefault("characteristic", Set.of());
            if (characteristics.isEmpty()) {
                return;
            }
            Map<String, Integer> celebrityIds = uniqueCelebrityIds(c);
            if (celebrityIds.isEmpty()) {
                return;
            }
            String type = AssetTypes.normalize(contentType);
            for (String tag : characteristics) {
                if (tag == null) {
                    continue;
                }
                String lower = tag.toLowerCase(Locale.ROOT);
                String relationType = null;
                String value = null;
                if (AssetTypes.MOVIE.equals(type)) {
                    if (lower.startsWith(MetadataNormalizer.PREFIX_DIRECTOR)) {
                        relationType = "directed_by";
                        value = tag.substring(MetadataNormalizer.PREFIX_DIRECTOR.length());
                    } else if (lower.startsWith(MetadataNormalizer.PREFIX_WRITER)) {
                        relationType = "written_by";
                        value = tag.substring(MetadataNormalizer.PREFIX_WRITER.length());
                    } else if (lower.startsWith(MetadataNormalizer.PREFIX_CAST)) {
                        relationType = "acted_in";
                        value = tag.substring(MetadataNormalizer.PREFIX_CAST.length());
                    }
                } else if (AssetTypes.SONG.equals(type)
                        && lower.startsWith(MetadataNormalizer.PREFIX_ARTIST)) {
                    relationType = "performed_by";
                    value = tag.substring(MetadataNormalizer.PREFIX_ARTIST.length());
                }
                if (relationType == null || value == null) {
                    continue;
                }
                Integer target = celebrityIds.get(Normalization.normalizeTitle(value));
                if (target != null && target != contentId) {
                    ContentRelationDao.add(c, contentId, target, relationType);
                }
            }
        } catch (SQLException ignored) {
            // Supporting relationship metadata.
        }
    }

    private static Map<String, Integer> uniqueCelebrityIds(Connection c) throws SQLException {
        Map<String, Integer> ids = new LinkedHashMap<>();
        Set<String> ambiguous = new LinkedHashSet<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT content_id, title FROM content
                 WHERE content_type = 'celebrity'
                   AND deleted_at IS NULL AND cleared_at IS NULL
                """);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String key = Normalization.normalizeTitle(rs.getString(2));
                if (key.isEmpty()) {
                    continue;
                }
                int id = rs.getInt(1);
                Integer existing = ids.putIfAbsent(key, id);
                if (existing != null && existing != id) {
                    ambiguous.add(key);
                }
            }
        }
        for (String key : ambiguous) {
            ids.remove(key);
        }
        return ids;
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private static void enqueue(int contentId, String provider, String jobType) {
        try {
            SyncJobDao.enqueue(contentId, provider, jobType);
        } catch (SQLException | RuntimeException ignored) {
            // Queue is best effort; gameplay still has a legacy fallback.
        }
    }

    private static String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "international";
        }
        return category.trim().toLowerCase(Locale.ROOT);
    }

    private static String primaryArtist(MetadataNormalizer.NormalizedMetadata meta,
                                        GeniusSong song) {
        if (meta != null) {
            Set<String> artists = meta.tags().get(MetadataNormalizer.CATEGORY_CHARACTERISTIC);
            if (artists != null) {
                String prefix = MetadataNormalizer.PREFIX_ARTIST;
                for (String tag : artists) {
                    if (tag != null && tag.toLowerCase(Locale.ROOT).startsWith(prefix)
                            && tag.length() > prefix.length()) {
                        return tag.substring(prefix.length()).trim();
                    }
                }
            }
        }
        if (song != null && !safe(song.artist()).isEmpty()) {
            String artist = song.artist().trim();
            int split = artist.indexOf('&') >= 0 ? artist.indexOf('&') : artist.indexOf(',');
            return (split > 0 ? artist.substring(0, split) : artist).trim();
        }
        return "";
    }

    private static String pickGenre(MetadataNormalizer.NormalizedMetadata meta,
                                    ItunesTrack track) {
        if (track != null && !safe(track.primaryGenreName()).isEmpty()) {
            return track.primaryGenreName().trim();
        }
        if (meta != null && meta.genres() != null && !meta.genres().isEmpty()) {
            return meta.genres().get(0);
        }
        return "";
    }

    private static String firstArtistTag(ContentProfile profile) {
        if (profile == null) {
            return "";
        }
        for (String tag : profile.tags(MetadataNormalizer.CATEGORY_CHARACTERISTIC)) {
            if (tag != null && tag.toLowerCase(Locale.ROOT)
                    .startsWith(MetadataNormalizer.PREFIX_ARTIST)
                    && tag.length() > MetadataNormalizer.PREFIX_ARTIST.length()) {
                return tag.substring(MetadataNormalizer.PREFIX_ARTIST.length()).trim();
            }
        }
        return "";
    }

    private static String firstGenreFromProfile(ContentProfile profile) {
        if (profile == null || profile.genres() == null || profile.genres().isEmpty()) {
            return "";
        }
        for (String genre : profile.genres()) {
            if (genre != null && !genre.isBlank()) {
                return genre.trim();
            }
        }
        return "";
    }

    private static int parsePositiveInt(String value) {
        if (value == null) {
            return 0;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return Math.max(0, parsed);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String tmdbUrl(int id) {
        return "https://www.themoviedb.org/movie/" + id;
    }

    private static String geniusUrl(GeniusSong song) {
        if (song != null && !safe(song.url()).isEmpty()) {
            return song.url().trim();
        }
        return "https://genius.com/songs/" + (song == null ? 0 : song.id());
    }

    private static String itunesUrl(long id) {
        return "https://music.apple.com/song/" + id;
    }

    private static String wikidataUrl(String qid) {
        return "https://www.wikidata.org/wiki/" + safe(qid).toUpperCase(Locale.ROOT);
    }

    /** Exposed for scheduler classification of retryable provider failures. */
    public static boolean isRetryable(Throwable error) {
        if (error == null) {
            return false;
        }
        if (error instanceof ProviderException provider) {
            return provider.unavailable() || isRetryable(provider.getCause());
        }
        if (error instanceof ApiException api) {
            return api.retryable();
        }
        if (error instanceof IOException) {
            String message = safe(error.getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains("rejected") || message.contains("not configured")
                    || message.contains("not set up") || message.contains("no tmdb api key")
                    || message.contains("no genius") || message.contains("invalid")) {
                return false;
            }
            return true;
        }
        if (error instanceof SQLException) {
            return true;
        }
        return false;
    }
}
