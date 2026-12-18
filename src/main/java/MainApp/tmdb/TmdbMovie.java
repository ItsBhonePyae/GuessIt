package MainApp.tmdb;

import java.util.List;

/**
 * One movie returned by TMDB. Search results carry the basic fields; the
 * details call adds the genre list and runtime.
 */
public record TmdbMovie(int id, String title, String originalTitle, int year,
                        String overview, String posterPath, String originalLanguage,
                        List<String> genres, int runtimeMinutes, double voteAverage) {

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

    /** Domestic (Indian) releases map to the domestic category in content. */
    public String category() {
        String language = originalLanguage == null ? "" : originalLanguage.toLowerCase();
        return switch (language) {
            case "hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "gu", "ur" -> "domestic";
            default -> "international";
        };
    }

    public String firstGenre() {
        return genres.isEmpty() ? "" : genres.get(0);
    }
}
