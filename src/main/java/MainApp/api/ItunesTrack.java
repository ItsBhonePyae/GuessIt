package MainApp.api;

/**
 * One song row returned by the public iTunes Search API. The track id is an
 * iTunes identifier and is never treated as a Genius identifier.
 */
public record ItunesTrack(long trackId, String trackName, String artistName,
                          String collectionName, String primaryGenreName,
                          String releaseDate, String artworkUrl100,
                          String previewUrl, long artistId, String country) {

    public ItunesTrack {
        artistName = artistName == null ? "" : artistName.trim();
        trackName = trackName == null ? "" : trackName.trim();
        collectionName = collectionName == null ? "" : collectionName;
        primaryGenreName = primaryGenreName == null ? "" : primaryGenreName.trim();
        releaseDate = releaseDate == null ? "" : releaseDate;
        artworkUrl100 = artworkUrl100 == null ? "" : artworkUrl100;
        previewUrl = previewUrl == null ? "" : previewUrl;
        country = country == null ? "" : country.trim();
    }

    /** Backwards-compatible constructor for enrichment callers. */
    public ItunesTrack(long trackId, String trackName, String artistName,
                       String collectionName, String primaryGenreName,
                       String releaseDate, String artworkUrl100,
                       String previewUrl) {
        this(trackId, trackName, artistName, collectionName, primaryGenreName,
                releaseDate, artworkUrl100, previewUrl, 0L, "");
    }

    public Integer releaseYear() {
        return MainApp.util.Normalization.parseYear(releaseDate);
    }

    public boolean hasArtwork() {
        return artworkUrl100 != null && !artworkUrl100.isBlank();
    }
}
