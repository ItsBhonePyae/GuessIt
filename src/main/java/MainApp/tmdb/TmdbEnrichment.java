package MainApp.tmdb;

import MainApp.admin.dao.AssetAdminDao;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Finds the poster of an existing asset on TMDB and stores it next to the
 * others. Used for assets that were added before the TMDB integration (and for
 * titles whose poster download failed the first time).
 */
public final class TmdbEnrichment {

    private TmdbEnrichment() {
    }

    /** One completed attempt, ready to be shown in the page status line. */
    public record Outcome(int contentId, String title, boolean ok, String message) {
    }

    /**
     * Looks the title up, picks the closest TMDB result, downloads its poster
     * and writes the metadata onto the content row.
     */
    public static Outcome fetchPoster(AssetAdminDao.PosterTarget target) {
        String title = target.title() == null ? "" : target.title();
        try {
            List<TmdbMovie> results = TmdbClient.search(title);
            if (results.isEmpty()) {
                return new Outcome(target.id(), title, false, "no match");
            }
            TmdbMovie match = bestMatch(title, results)
                    .orElse(results.get(0));

            TmdbMovie full = match;
            try {
                TmdbMovie details = TmdbClient.details(match.id());
                if (details != null && details.id() > 0) {
                    full = details;
                }
            } catch (IOException ignored) {
                // The search result already carries title, year and poster.
            }

            String poster = PosterStore.download(full);
            AssetAdminDao.savePoster(target.id(), poster, full.id(), full.year(),
                    full.overview());
            return new Outcome(target.id(), title, true, poster);
        } catch (IOException | java.sql.SQLException | RuntimeException e) {
            String message = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName() : e.getMessage();
            return new Outcome(target.id(), title, false, message);
        }
    }

    /** Exact title first, then "starts with", then any result containing the words. */
    static Optional<TmdbMovie> bestMatch(String title, List<TmdbMovie> results) {
        String wanted = normalize(title);
        if (wanted.isEmpty()) {
            return Optional.empty();
        }
        TmdbMovie exactTitle = null;
        TmdbMovie startsWith = null;
        TmdbMovie contains = null;
        for (TmdbMovie movie : results) {
            String candidate = normalize(movie.title());
            if (candidate.isEmpty()) {
                candidate = normalize(movie.originalTitle());
            }
            if (candidate.equals(wanted)) {
                if (exactTitle == null) {
                    exactTitle = movie;
                }
            } else if (candidate.startsWith(wanted) || wanted.startsWith(candidate)) {
                if (startsWith == null) {
                    startsWith = movie;
                }
            } else if (candidate.contains(wanted) || wanted.contains(candidate)) {
                if (contains == null) {
                    contains = movie;
                }
            }
        }
        return Optional.ofNullable(exactTitle != null ? exactTitle
                : startsWith != null ? startsWith : contains);
    }

    /** Lowercase, no punctuation, no leading articles, no year. */
    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String cleaned = value.toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\b(19|20)\\d{2}\\b", " ")
                .replaceAll("&", " and ")
                .replaceAll("[^a-z0-9]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
        for (String article : new String[]{"the ", "a ", "an "}) {
            if (cleaned.startsWith(article) && cleaned.length() > article.length()) {
                cleaned = cleaned.substring(article.length());
                break;
            }
        }
        return cleaned;
    }
}
