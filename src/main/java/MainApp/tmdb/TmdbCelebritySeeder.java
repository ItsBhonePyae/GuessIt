package MainApp.tmdb;

import MainApp.dao.AssetDao;

import java.util.List;
import java.util.Locale;

/**
 * Fetches five test celebrities from TMDB and stores them in the content
 * table, following the same path as the movie pipeline:
 *
 * <pre>
 *   TmdbClient.searchCelebrities(name)  ->  celebrityDetails(id)
 *   PosterStore.download(celebrity)     ->  AssetDao.insertAsset(...)
 * </pre>
 *
 * Run from the project root (needs TMDB_API_KEY and the database settings
 * in .env):
 *
 * <pre>
 *   java --module-path "target\classes;..." \
 *        -m com.example.javagroupproject/MainApp.tmdb.TmdbCelebritySeeder
 * </pre>
 */
public final class TmdbCelebritySeeder {

    private static final String CONTENT_TYPE = "celebrity";
    private static final int OVERVIEW_LIMIT = 900;

    /** Five well-known names so the test rows have photos and biographies. */
    private static final String[] TEST_NAMES = {
            "Zendaya",
            "Tom Holland",
            "Dwayne Johnson",
            "Rihanna",
            "Megan Fox"
    };

    private TmdbCelebritySeeder() {
    }

    public static void main(String[] args) throws Exception {
        if (!TmdbClient.configured()) {
            System.out.println("TMDB_API_KEY is not configured (.env or environment variable).");
            return;
        }

        int inserted = 0;
        for (String wanted : TEST_NAMES) {
            try {
                TmdbCelebrity celebrity = findCelebrity(wanted);
                if (celebrity == null) {
                    System.out.println("No TMDB match for " + wanted);
                    continue;
                }
                if (AssetDao.contentExists(CONTENT_TYPE, celebrity.id())) {
                    System.out.println("Already in the database: " + celebrity.name()
                            + " (tmdb " + celebrity.id() + ")");
                    continue;
                }

                String posterFile = celebrity.hasPoster()
                        ? PosterStore.download(celebrity) : null;

                AssetDao.NewAsset asset = new AssetDao.NewAsset(
                        CONTENT_TYPE,
                        celebrity.name(),
                        category(celebrity),
                        true,
                        List.of(),                       // no genres for people
                        List.of(),                       // no hints
                        List.of(),                       // no video scenes
                        posterFile,
                        celebrity.id(),
                        celebrity.birthYear(),
                        overview(celebrity));
                int contentId = AssetDao.insertAsset(asset);
                inserted++;
                System.out.println("Inserted content_id=" + contentId + "  "
                        + celebrity.name() + "  (tmdb " + celebrity.id() + ")"
                        + "  poster=" + posterFile);
            } catch (Exception e) {
                // One failing name must not stop the other four.
                System.out.println("Could not insert " + wanted + ": " + e.getMessage());
            }
        }
        System.out.println("Done: " + inserted + " celebrity record(s) inserted.");
    }

    /** Search first, then load the full person record (birthday, biography). */
    static TmdbCelebrity findCelebrity(String wanted) throws Exception {
        List<TmdbCelebrity> results = TmdbClient.searchCelebrities(wanted);
        if (results.isEmpty()) {
            return null;
        }
        TmdbCelebrity match = bestMatch(wanted, results);
        TmdbCelebrity full = TmdbClient.celebrityDetails(match.id());
        return full.id() > 0 ? full : match;
    }

    /** Exact name first, then a name that starts with the wanted text. */
    static TmdbCelebrity bestMatch(String wanted, List<TmdbCelebrity> results) {
        String key = TmdbEnrichment.normalize(wanted);
        TmdbCelebrity startsWith = null;
        for (TmdbCelebrity celebrity : results) {
            String candidate = TmdbEnrichment.normalize(celebrity.name());
            if (candidate.equals(key)) {
                return celebrity;
            }
            if (startsWith == null
                    && (candidate.startsWith(key) || key.startsWith(candidate))) {
                startsWith = celebrity;
            }
        }
        return startsWith != null ? startsWith : results.get(0);
    }

    /** TMDB gives no nationality enum; place of birth is the closest signal. */
    private static String category(TmdbCelebrity celebrity) {
        String place = celebrity.placeOfBirth() == null
                ? "" : celebrity.placeOfBirth().toLowerCase(Locale.ROOT);
        return place.contains("india") ? "domestic" : "international";
    }

    private static String overview(TmdbCelebrity celebrity) {
        String bio = celebrity.biography() == null ? "" : celebrity.biography().trim();
        if (bio.length() <= OVERVIEW_LIMIT) {
            return bio.isEmpty() ? null : bio;
        }
        return bio.substring(0, OVERVIEW_LIMIT) + "...";
    }
}
