package MainApp.model;

/** Lightweight content row used by import, enrichment and live question services. */
public record ContentInfo(int contentId, String contentType, String title, String category,
                          boolean active, boolean questionEligible, Integer releaseYear,
                          String posterFile, String overview, int tmdbId) {
}
