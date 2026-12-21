package MainApp.tmdb;

import java.util.List;
import java.util.Locale;

/**
 * One movie returned by TMDB. Search results carry the basic fields; the
 * details call adds the genre list and runtime.
 */
public record TmdbMovie(int id, String title, String originalTitle, int year,
                        String overview, String posterPath, String originalLanguage,
                        List<String> originCountries, List<String> genres,
                        int runtimeMinutes, double voteAverage) {

    public boolean hasPoster() {
        return posterPath != null && !posterPath.isBlank();
    }

    /** "2010 · Fantasy, Adventure" style line for lists and cards. */
    public String metaLine() {
        StringBuilder out = new StringBuilder();
        if (year > 0) {
            out.append(year);
        }
        if (!genres.isEmpty()) {
            if (!out.isEmpty()) {
                out.append(" · ");
            }
            out.append(String.join(", ", genres));
        }
        return out.toString();
    }

    /** Domestic means Myanmar releases; every other country is international. */
    public String category() {
        String language = originalLanguage == null
                ? "" : originalLanguage.trim().toLowerCase(Locale.ROOT);
        if ("my".equals(language) || "bur".equals(language)) {
            return "domestic";
        }
        if (originCountries != null) {
            for (String country : originCountries) {
                if (country != null && "MM".equalsIgnoreCase(country.trim())) {
                    return "domestic";
                }
            }
        }
        return "international";
    }

    public String firstGenre() {
        return genres.isEmpty() ? "" : genres.get(0);
    }
}
