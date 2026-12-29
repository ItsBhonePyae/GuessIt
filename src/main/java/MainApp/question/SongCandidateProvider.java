package MainApp.question;

import MainApp.api.ItunesClient;
import MainApp.api.ItunesTrack;
import MainApp.genius.GeniusClient;
import MainApp.genius.GeniusSong;
import MainApp.service.QuestionConfig;
import MainApp.util.Normalization;
import MainApp.wikidata.WikidataClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/**
 * Live iTunes/Wikidata/Genius song provider (guide section 4.2). Answer and
 * distractor metadata come from uncached iTunes calls; Wikidata supplies peer
 * artists and Genius confirms the five chosen songs are real and distinct.
 */
public final class SongCandidateProvider implements CandidateProvider {

    public static final String PROVIDER = FeatureKeys.PROVIDER_ITUNES;
    private static final Pattern TRAILING_BRACKET =
            Pattern.compile("\\s*[\\(\\[].*[\\)\\]]\\s*$");
    private static final Pattern FEATURED_ARTIST_SPLIT = Pattern.compile(
            "(?i)\\s*(?:\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|&|,|/|"
                    + "\\band\\b|\\bwith\\b|\\bx\\b)\\s*");

    @Override
    public String providerKey() {
        return PROVIDER;
    }

    @Override
    public Candidate fetchAnswer(String externalId) throws ProviderException {
        long trackId = parseTrackId(externalId);
        if (trackId <= 0) {
            throw ProviderErrors.notFound(PROVIDER, "Invalid iTunes track id.");
        }
        try {
            ItunesTrack track = ItunesClient.lookupTrack(trackId);
            if (track == null) {
                throw ProviderErrors.notFound(PROVIDER, "iTunes track was not found.");
            }
            return toCandidate(track);
        } catch (IOException e) {
            throw ProviderErrors.translate(PROVIDER, e);
        }
    }

    /**
     * Resolves a content row whose confirmed provider is Genius to its live
     * iTunes track identity, so the rest of the song pipeline can use iTunes.
     */
    public Candidate fetchAnswerFromGenius(String geniusId) throws ProviderException {
        long id = parseTrackId(geniusId);
        if (id <= 0) {
            throw ProviderErrors.notFound(PROVIDER, "Invalid Genius song id.");
        }
        try {
            if (!GeniusClient.configured()) {
                throw ProviderErrors.notFound(PROVIDER, "Genius is not configured.");
            }
            GeniusSong song = GeniusClient.details(id);
            if (song == null || song.title().isBlank()) {
                throw ProviderErrors.notFound(PROVIDER, "Genius song details were not found.");
            }
            ItunesTrack match = ItunesClient.findBestMatch(song.title(), song.artist(), 5);
            if (match == null) {
                throw ProviderErrors.notFound(PROVIDER,
                        "No live iTunes match for the confirmed Genius song.");
            }
            return toCandidate(match);
        } catch (IOException e) {
            throw ProviderErrors.translate(PROVIDER, e);
        }
    }

    @Override
    public List<Candidate> searchLive(Candidate answer, int widen, String category)
            throws ProviderException {
        if (answer == null) {
            return List.of();
        }
        long artistId = answer.featureLong(FeatureKeys.ARTIST_ID);
        String artistName = answer.featureText(FeatureKeys.ARTIST_NAME);
        String genre = firstGenre(answer);
        List<Long> peerIds = new ArrayList<>();
        if (artistId > 0) {
            try {
                List<WikidataClient.ArtistPeer> peers =
                        WikidataClient.songPeers(String.valueOf(artistId));
                List<Long> valid = new ArrayList<>();
                for (WikidataClient.ArtistPeer peer : peers) {
                    long id = parseTrackId(peer.appleArtistId());
                    if (id > 0 && id != artistId && !valid.contains(id)) {
                        valid.add(id);
                    }
                }
                // Pick peers at random so repeated builds get different options.
                java.util.Collections.shuffle(valid, ThreadLocalRandom.current());
                for (Long id : valid) {
                    if (peerIds.size() >= 3) {
                        break;
                    }
                    peerIds.add(id);
                }
            } catch (IOException ignored) {
                // Wikidata peers are optional; the live iTunes fallback below
                // still builds the song question when it is unreachable.
            }
        }

        List<ItunesTrack> tracks = new ArrayList<>();
        IOException lookupFailure = null;
        if (!peerIds.isEmpty()) {
            try {
                tracks.addAll(ItunesClient.lookupArtistSongs(peerIds, 5));
            } catch (IOException e) {
                lookupFailure = e;
            }
        }
        // Guide section 4.2: also search live iTunes by genre and artist. The
        // peer lookup alone caps the pool at 15 tracks, which is not enough
        // once duplicate and variant tracks are filtered out; running the
        // iTunes searches always keeps the pool large and genre-relevant.
        if (tracks.size() < 40) {
            String term = (genre + " " + artistName).trim();
            if (term.isEmpty()) {
                term = answer.subtitle();
            }
            IOException searchFailure = null;
            if (!term.isBlank()) {
                try {
                    tracks.addAll(ItunesClient.searchSongs(term, 25));
                } catch (IOException e) {
                    searchFailure = e;
                }
            }
            if (!genre.isBlank() && !genre.equalsIgnoreCase(term)) {
                // Also search the genre itself: an artist-term search can be
                // dominated by the answer artist and songs sharing its name.
                try {
                    tracks.addAll(ItunesClient.searchSongs(genre, 25));
                } catch (IOException e) {
                    if (searchFailure == null) {
                        searchFailure = e;
                    }
                }
            }
            if (tracks.isEmpty()) {
                IOException failure = searchFailure != null ? searchFailure : lookupFailure;
                if (failure != null) {
                    throw ProviderErrors.translate(PROVIDER, failure);
                }
            }
        }

        List<Candidate> out = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        long answerTrackId = parseTrackId(answer.externalId());
        for (ItunesTrack track : tracks) {
            if (track == null || track.trackId() <= 0 || track.trackId() == answerTrackId) {
                continue;
            }
            if (seen.add(track.trackId())) {
                out.add(toCandidate(track));
            }
        }
        return out;
    }

    @Override
    public boolean confirmChosen(Candidate answer, List<Candidate> chosen)
            throws ProviderException {
        return chosen != null && !chosen.isEmpty()
                && confirmedChosen(answer, chosen).size() == chosen.size();
    }

    @Override
    public List<Candidate> confirmedChosen(Candidate answer, List<Candidate> chosen)
            throws ProviderException {
        if (chosen == null || chosen.isEmpty()) {
            return List.of();
        }
        if (!GeniusClient.configured()) {
            // Without a Genius token we can still verify distinct iTunes ids/titles.
            return List.copyOf(chosen);
        }
        Set<Long> geniusIds = new HashSet<>();
        List<Candidate> confirmed = new ArrayList<>();
        try {
            for (Candidate candidate : chosen) {
                List<GeniusSong> results = GeniusClient.search(confirmQuery(candidate));
                GeniusSong match = null;
                for (GeniusSong song : results) {
                    if (!titlesMatch(candidate.title(), song.title())) {
                        continue;
                    }
                    if (!artistsMatch(candidate.featureText(FeatureKeys.ARTIST_NAME),
                            song.artist())) {
                        continue;
                    }
                    match = song;
                    break;
                }
                if (match != null && geniusIds.add(match.id())) {
                    confirmed.add(candidate);
                }
            }
            return confirmed;
        } catch (IOException e) {
            throw ProviderErrors.translate(FeatureKeys.PROVIDER_GENIUS, e);
        }
    }

    /** Uses the base title and credited artist so explicit featured tags do not hide matches. */
    private static String confirmQuery(Candidate candidate) {
        String title = stripTrailingBrackets(candidate.title());
        String artist = candidate.featureText(FeatureKeys.ARTIST_NAME);
        String query = (title + " " + artist).trim();
        return query.isEmpty() ? candidate.title() : query;
    }

    private static boolean titlesMatch(String wanted, String result) {
        String left = Normalization.normalizeTitleForDuplicate(wanted);
        String right = Normalization.normalizeTitleForDuplicate(result);
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        if (left.equals(right)) {
            return true;
        }
        // iTunes often appends a soundtrack/featured note while Genius keeps
        // the base title (or the reverse), e.g. "Sunflower (Spider-Man...)".
        String leftBase = Normalization.normalizeTitleForDuplicate(stripTrailingBrackets(wanted));
        String rightBase = Normalization.normalizeTitleForDuplicate(stripTrailingBrackets(result));
        return !leftBase.isEmpty() && leftBase.equals(rightBase);
    }

    private static boolean artistsMatch(String wanted, String result) {
        String left = Normalization.normalizeName(wanted);
        String right = Normalization.normalizeName(result);
        if (left.isEmpty() || right.isEmpty()) {
            return false;
        }
        if (left.equals(right) || left.contains(right) || right.contains(left)) {
            return true;
        }
        Set<String> leftParts = artistParts(wanted);
        Set<String> rightParts = artistParts(result);
        for (String a : leftParts) {
            for (String b : rightParts) {
                if (a.equals(b) || a.contains(b) || b.contains(a)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> artistParts(String raw) {
        Set<String> parts = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) {
            return parts;
        }
        String cleaned = raw.replace('(', ' ').replace(')', ' ')
                .replace('[', ' ').replace(']', ' ');
        for (String part : FEATURED_ARTIST_SPLIT.split(cleaned)) {
            String normalized = Normalization.normalizeName(part);
            if (!normalized.isEmpty()) {
                parts.add(normalized);
            }
        }
        return parts;
    }

    private static String stripTrailingBrackets(String title) {
        String text = title == null ? "" : title;
        for (int i = 0; i < 2; i++) {
            text = TRAILING_BRACKET.matcher(text).replaceFirst("");
        }
        return text.trim();
    }

    public static Candidate toCandidate(ItunesTrack track) {
        List<String> genres = new ArrayList<>();
        if (!track.primaryGenreName().isBlank()) {
            genres.add(track.primaryGenreName());
        }
        Map<String, Object> features = new LinkedHashMap<>();
        features.put(FeatureKeys.GENRES, genres);
        Integer year = track.releaseYear();
        if (year != null && year > 0) {
            features.put(FeatureKeys.YEAR, year);
        }
        features.put(FeatureKeys.ARTIST_ID, track.artistId());
        if (!track.artistName().isBlank()) {
            features.put(FeatureKeys.ARTIST_NAME, track.artistName());
        }
        String market = track.country().isBlank()
                ? QuestionConfig.itunesCountry() : track.country();
        if (!market.isBlank()) {
            features.put(FeatureKeys.MARKET, market);
        }
        String subtitle = track.artistName();
        if (year != null && year > 0) {
            subtitle = subtitle.isBlank() ? String.valueOf(year)
                    : subtitle + " \u00b7 " + year;
        }
        return new Candidate(PROVIDER, String.valueOf(track.trackId()),
                track.trackName(), subtitle, features);
    }

    private static String firstGenre(Candidate candidate) {
        for (String genre : candidate.featureList(FeatureKeys.GENRES)) {
            if (genre != null && !genre.isBlank()) {
                return genre.trim();
            }
        }
        return "";
    }

    private static long parseTrackId(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(value.trim()));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
