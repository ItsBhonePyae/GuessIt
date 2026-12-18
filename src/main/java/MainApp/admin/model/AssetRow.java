package MainApp.admin.model;

/** One content row with its first hint, genre and poster for the card grid. */
public record AssetRow(int id, String type, String title, String category, String hint,
                       String difficulty, String duration, String status, String createdAt,
                       String posterFile, String genre, int year, String overview) {

    /** Two-line meta used under the title on an asset card. */
    public String metaLine() {
        StringBuilder out = new StringBuilder(type);
        if (genre != null && !genre.isBlank()) {
            out.append(" · ").append(genre);
        }
        if (year > 0) {
            out.append(" · ").append(year);
        }
        return out.toString();
    }

    public boolean deleted() {
        return "Deleted".equals(status);
    }

    public boolean active() {
        return "Active".equals(status);
    }
}
