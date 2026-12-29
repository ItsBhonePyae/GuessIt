package MainApp.tmdb;

import java.util.List;

/**
 * Normalized provider response for one confirmed movie: details, credits,
 * keywords, TMDB recommendations and similar-movie candidates. TMDB lists are
 * stored metadata only; multiple-choice distractors are searched live when a
 * question is built.
 */
public record TmdbMovieEnrichment(
        TmdbMovie movie,
        List<String> productionCountries,
        List<String> directors,
        List<String> writers,
        List<String> cast,
        List<String> keywords,
        List<TmdbMovie> recommendations,
        List<TmdbMovie> similar) {

    public TmdbMovieEnrichment {
        productionCountries = productionCountries == null ? List.of() : List.copyOf(productionCountries);
        directors = directors == null ? List.of() : List.copyOf(directors);
        writers = writers == null ? List.of() : List.copyOf(writers);
        cast = cast == null ? List.of() : List.copyOf(cast);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
        similar = similar == null ? List.of() : List.copyOf(similar);
    }
}
