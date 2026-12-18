package MainApp.genius;

/** One song returned by Genius search. */
public record GeniusSong(long id, String title, String artist, String album,
                         String releaseDate, String artUrl, String url,
                         String description) {

    public boolean hasArt() {
        return artUrl != null && !artUrl.isBlank();
    }

    /** "Artist • Album • Release date" style line for result lists. */
    public String metaLine() {
        StringBuilder out = new StringBuilder();
        append(out, artist);
        append(out, album);
        append(out, releaseDate);
        return out.toString();
    }

    private static void append(StringBuilder out, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!out.isEmpty()) {
            out.append(" \u2022 ");
        }
        out.append(value.trim());
    }
}
