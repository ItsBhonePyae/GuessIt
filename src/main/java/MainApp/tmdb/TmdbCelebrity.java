package MainApp.tmdb;

/**
 * One celebrity (TMDB person) returned by TMDB. Search results carry the
 * basic fields plus the titles they are known for; the details call adds the
 * birthday, the place of birth and the biography.
 */
public record TmdbCelebrity(int id, String name, String originalName,
                           String knownForDepartment, String posterPath, String knownFor,
                           String originalLanguage, String birthday, String placeOfBirth,
                           String biography) {

    public boolean hasPoster() {
        return posterPath != null && !posterPath.isBlank();
    }

    //Acting .
    public String metaLine() {
        StringBuilder out = new StringBuilder();
        if (knownForDepartment != null) {
            out.append(knownForDepartment);
        }
        if (knownFor != null && !knownFor.isEmpty()) {
            if (!out.isEmpty()) {
                out.append(" · ");
            }
            out.append(String.join(", ", knownFor));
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

    /** 1970-05-01 -> 1970; 0 when TMDB has no birthday. */
    public int birthYear() {
        if (birthday == null || birthday.length() < 4) {
            return 0;
        }
        try {
            return Integer.parseInt(birthday.substring(0, 4));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
