package MainApp.service;

import MainApp.api.ItunesTrack;
import MainApp.genius.GeniusSong;
import MainApp.tmdb.TmdbMovie;
import MainApp.tmdb.TmdbMovieEnrichment;
import MainApp.util.Normalization;
import MainApp.wikidata.WikidataPerson;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Converts provider responses into canonical internal genres, tag maps and
 * basic text fields. Tag naming conventions:
 * <ul>
 *   <li>movie: {@code keyword}/{@code theme}/{@code mood} tags plus
 *       {@code Characteristic: Director:}, {@code Cast:}, {@code Writer:},
 *       {@code Country:}</li>
 *   <li>song: {@code theme}/{@code mood} tags plus {@code Characteristic:
 *       Artist:}, {@code Album:}, {@code Language:}</li>
 *   <li>celebrity: {@code Profession} tags plus {@code Characteristic:
 *       Country:}, {@code Notable work:}, {@code Collaborator:},
 *       {@code Award:}, {@code Education:}, {@code Birth year:}</li>
 * </ul>
 */
public final class MetadataNormalizer {

    public static final String CATEGORY_THEME = "theme";
    public static final String CATEGORY_MOOD = "mood";
    public static final String CATEGORY_KEYWORD = "keyword";
    public static final String CATEGORY_PROFESSION = "profession";
    public static final String CATEGORY_CHARACTERISTIC = "characteristic";

    public static final String PREFIX_DIRECTOR = "director:";
    public static final String PREFIX_WRITER = "writer:";
    public static final String PREFIX_CAST = "cast:";
    public static final String PREFIX_COUNTRY = "country:";
    public static final String PREFIX_ARTIST = "artist:";
    public static final String PREFIX_ALBUM = "album:";
    public static final String PREFIX_LANGUAGE = "language:";
    public static final String PREFIX_NOTABLE_WORK = "notable work:";
    public static final String PREFIX_COLLABORATOR = "collaborator:";
    public static final String PREFIX_AWARD = "award:";
    public static final String PREFIX_EDUCATION = "education:";
    public static final String PREFIX_BIRTH_YEAR = "birth year:";

    private static final Map<String, String> THEME_KEYWORDS = Map.ofEntries(
            Map.entry("space", "space"),
            Map.entry("space travel", "space"),
            Map.entry("outer space", "space"),
            Map.entry("astronaut", "space"),
            Map.entry("time travel", "time"),
            Map.entry("time", "time"),
            Map.entry("survival", "survival"),
            Map.entry("family", "family"),
            Map.entry("love", "love"),
            Map.entry("romance", "love"),
            Map.entry("war", "war"),
            Map.entry("world war ii", "war"),
            Map.entry("crime", "crime"),
            Map.entry("heist", "heist"),
            Map.entry("superhero", "superhero"),
            Map.entry("magic", "magic"),
            Map.entry("friendship", "friendship"),
            Map.entry("revenge", "revenge"),
            Map.entry("identity", "identity"),
            Map.entry("artificial intelligence", "artificial intelligence"),
            Map.entry("robot", "artificial intelligence"),
            Map.entry("apocalypse", "apocalypse"),
            Map.entry("coming of age", "coming of age"),
            Map.entry("politics", "politics"),
            Map.entry("music", "music"),
            Map.entry("sport", "sports"),
            Map.entry("sports", "sports"),
            Map.entry("science", "science"),
            Map.entry("exploration", "exploration"),
            Map.entry("betrayal", "betrayal"),
            Map.entry("redemption", "redemption"),
            Map.entry("isolation", "isolation"),
            Map.entry("heartbreak", "heartbreak"),
            Map.entry("memories", "memories"),
            Map.entry("separation", "separation"));

    private static final Map<String, String> MOOD_KEYWORDS = Map.ofEntries(
            Map.entry("dark", "dark"),
            Map.entry("romantic", "romantic"),
            Map.entry("romance", "romantic"),
            Map.entry("funny", "funny"),
            Map.entry("comedy", "funny"),
            Map.entry("thrilling", "thrilling"),
            Map.entry("thriller", "thrilling"),
            Map.entry("emotional", "emotional"),
            Map.entry("suspense", "suspenseful"),
            Map.entry("suspenseful", "suspenseful"),
            Map.entry("hopeful", "hopeful"),
            Map.entry("melancholic", "melancholic"),
            Map.entry("melancholy", "melancholic"),
            Map.entry("mysterious", "mysterious"),
            Map.entry("horror", "horror"),
            Map.entry("scary", "horror"));

    private MetadataNormalizer() {
    }

    /** Normalized fields ready to be saved into content/genre/tag tables. */
    public record NormalizedMetadata(String title, List<String> genres,
                                     Map<String, Set<String>> tags,
                                     Integer releaseYear, String overview) {
    }

    public static NormalizedMetadata fromTmdb(TmdbMovieEnrichment enrichment) {
        TmdbMovie movie = enrichment.movie();
        List<String> genres = canonicalList(movie.genres());
        Map<String, Set<String>> tags = new LinkedHashMap<>();

        List<String> keywords = new ArrayList<>();
        for (String keyword : enrichment.keywords()) {
            String canonical = canonicalTag(keyword);
            if (canonical.isEmpty() || keywords.contains(canonical)) {
                continue;
            }
            keywords.add(canonical);
            addTag(tags, CATEGORY_KEYWORD, canonical);
            String theme = THEME_KEYWORDS.get(Normalization.normalizeTitle(canonical));
            if (theme != null) {
                addTag(tags, CATEGORY_THEME, theme);
            }
            String mood = MOOD_KEYWORDS.get(Normalization.normalizeTitle(canonical));
            if (mood != null) {
                addTag(tags, CATEGORY_MOOD, mood);
            }
        }
        for (String genre : genres) {
            String lookup = Normalization.normalizeTitle(genre);
            String theme = THEME_KEYWORDS.get(lookup);
            if (theme != null) {
                addTag(tags, CATEGORY_THEME, theme);
            }
            String mood = MOOD_KEYWORDS.get(lookup);
            if (mood != null) {
                addTag(tags, CATEGORY_MOOD, mood);
            }
        }
        for (String director : enrichment.directors()) {
            addPrefixed(tags, PREFIX_DIRECTOR, director);
        }
        for (String writer : enrichment.writers()) {
            addPrefixed(tags, PREFIX_WRITER, writer);
        }
        for (String actor : enrichment.cast()) {
            addPrefixed(tags, PREFIX_CAST, actor);
        }
        List<String> countries = enrichment.productionCountries();
        if (countries.isEmpty()) {
            countries = movie.originCountries();
        }
        for (String country : countries) {
            addPrefixed(tags, PREFIX_COUNTRY, country);
        }
        return new NormalizedMetadata(movie.title(), genres, tags,
                movie.year() > 0 ? movie.year() : null, blankToNull(movie.overview()));
    }

    public static NormalizedMetadata fromSong(GeniusSong song, ItunesTrack track) {
        return fromSong(song, track, null);
    }

    /** Song variant that falls back to an admin/UI genre when iTunes has none. */
    public static NormalizedMetadata fromSong(GeniusSong song, ItunesTrack track,
                                               String fallbackGenre) {
        String title = track != null && !track.trackName().isBlank()
                ? track.trackName().trim()
                : song == null ? "" : safe(song.title());
        String genre = track == null ? "" : safe(track.primaryGenreName());
        if (genre.isEmpty()) {
            genre = safe(fallbackGenre);
        }
        List<String> genres = genre.isEmpty() ? List.of("Music") : List.of(genre);

        Map<String, Set<String>> tags = new LinkedHashMap<>();
        if (song != null) {
            for (String artist : splitArtists(song.artist())) {
                addPrefixed(tags, PREFIX_ARTIST, artist);
            }
            for (String featured : song.featuredArtists()) {
                for (String artist : splitArtists(featured)) {
                    addPrefixed(tags, PREFIX_ARTIST, artist);
                }
            }
            if (!safe(song.album()).isBlank()) {
                addPrefixed(tags, PREFIX_ALBUM, song.album());
            }
        }
        if (track != null) {
            for (String artist : splitArtists(track.artistName())) {
                addPrefixed(tags, PREFIX_ARTIST, artist);
            }
            if (!safe(track.collectionName()).isBlank()) {
                addPrefixed(tags, PREFIX_ALBUM, track.collectionName());
            }
        }
        String genreKey = Normalization.normalizeTitle(genre);
        String mood = MOOD_KEYWORDS.get(genreKey);
        if (mood != null) {
            addTag(tags, CATEGORY_MOOD, mood);
        }
        String theme = THEME_KEYWORDS.get(genreKey);
        if (theme != null) {
            addTag(tags, CATEGORY_THEME, theme);
        }

        Integer year = track == null ? null : track.releaseYear();
        if (year == null && song != null) {
            year = Normalization.parseYear(song.releaseDate());
        }
        String overview = song == null ? null : blankToNull(song.description());
        return new NormalizedMetadata(title, genres, tags, year, overview);
    }

    public static NormalizedMetadata fromWikidata(WikidataPerson person,
                                                   String fallbackTitle) {
        Map<String, Set<String>> tags = new LinkedHashMap<>();
        for (String occupation : person.occupations()) {
            addTag(tags, CATEGORY_PROFESSION, canonicalTag(occupation));
        }
        for (String country : person.countriesOfCitizenship()) {
            addPrefixed(tags, PREFIX_COUNTRY, country);
        }
        for (String work : person.notableWorks()) {
            addPrefixed(tags, PREFIX_NOTABLE_WORK, work);
        }
        for (String award : person.awards()) {
            addPrefixed(tags, PREFIX_AWARD, award);
        }
        for (String school : person.educatedAt()) {
            addPrefixed(tags, PREFIX_EDUCATION, school);
        }
        Integer birthYear = Normalization.parseYear(person.birthDate());
        if (birthYear != null && birthYear > 0) {
            addPrefixed(tags, PREFIX_BIRTH_YEAR, String.valueOf(birthYear));
        }
        String title = !safe(person.label()).isBlank() ? person.label() : fallbackTitle;
        return new NormalizedMetadata(title, List.of(), tags, null,
                blankToNull(person.description()));
    }

    /** Canonical stored tag text: trimmed, inner whitespace collapsed. */
    public static String canonicalTag(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replaceAll("\\s+", " ");
    }

    public static void addTag(Map<String, Set<String>> tags, String category, String name) {
        String canonical = canonicalTag(name);
        if (canonical.isEmpty() || canonical.length() > 100) {
            if (canonical.length() > 100) {
                canonical = Normalization.truncate(canonical, 100);
            } else {
                return;
            }
        }
        tags.computeIfAbsent(category, key -> new LinkedHashSet<>()).add(canonical);
    }

    private static void addPrefixed(Map<String, Set<String>> tags, String prefix,
                                    String name) {
        String canonical = canonicalTag(name);
        if (canonical.isEmpty()) {
            return;
        }
        String full = prefix + canonical;
        if (full.length() > 100) {
            full = full.substring(0, 100);
        }
        addTag(tags, CATEGORY_CHARACTERISTIC, full);
    }

    private static List<String> splitArtists(String value) {
        String raw = safe(value);
        if (raw.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        String[] parts = raw.split("\\s*(?:,|&|\\bfeat\\.?\\b|\\bfeaturing\\b|\\bwith\\b)\\s*",
                -1);
        for (String part : parts) {
            String trimmed = canonicalTag(part);
            if (!trimmed.isEmpty() && !out.contains(trimmed)) {
                out.add(trimmed);
            }
        }
        if (out.isEmpty()) {
            out.add(raw);
        }
        return out;
    }

    private static List<String> canonicalList(List<String> values) {
        List<String> out = new ArrayList<>();
        if (values == null) {
            return out;
        }
        for (String value : values) {
            String canonical = canonicalTag(value);
            if (!canonical.isEmpty() && !out.contains(canonical)) {
                out.add(canonical);
            }
        }
        return out;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
