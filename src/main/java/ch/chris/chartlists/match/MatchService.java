package ch.chris.chartlists.match;

import ch.chris.chartlists.match.MatchRepository.ResultRow;
import ch.chris.chartlists.match.MatchRepository.SearchBasis;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.SpotifyApiException;
import ch.chris.chartlists.spotify.SpotifyApi.Track;
import ch.chris.chartlists.spotify.SpotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Schritt 5: sucht Suchbasen in Spotify und protokolliert die Treffer mit Score.
 * Entscheidet nichts und schreibt nichts in Playlists.
 */
@Service
public class MatchService {

    private static final Logger log = LoggerFactory.getLogger(MatchService.class);
    public static final String SPOTIFY = "SPOTIFY";
    private static final int LIMIT = 10;

    public enum Level { SURE, UNCERTAIN, NONE, ERROR, NOT_SEARCHED }

    public record Summary(int searched, int sure, int uncertain, int none, int errors, boolean stoppedByRateLimit) {
        public String text() {
            String s = searched + " gesucht: " + sure + " sicher, " + uncertain + " unsicher, " + none + " nichts gefunden";
            if (errors > 0) {
                s += ", " + errors + " Fehler";
            }
            if (stoppedByRateLimit) {
                s += " – abgebrochen wegen Spotify-Rate-Limit, Rest beim nächsten Lauf";
            }
            return s + ".";
        }
    }

    private final SearchBasisLinker linker;
    private final MatchRepository repo;
    private final SpotifyApi api;
    private final SpotifyService spotify;
    private final double sureThreshold;
    private final double uncertainThreshold;

    public MatchService(SearchBasisLinker linker, MatchRepository repo, SpotifyApi api, SpotifyService spotify,
                        @Value("${app.match.threshold-sure:0.90}") double sureThreshold,
                        @Value("${app.match.threshold-uncertain:0.60}") double uncertainThreshold) {
        this.linker = linker;
        this.repo = repo;
        this.api = api;
        this.spotify = spotify;
        this.sureThreshold = sureThreshold;
        this.uncertainThreshold = uncertainThreshold;
    }

    public Level level(Double bestScore, String error) {
        if (error != null) {
            return Level.ERROR;
        }
        if (bestScore == null) {
            return Level.NONE;
        }
        if (bestScore >= sureThreshold) {
            return Level.SURE;
        }
        return bestScore >= uncertainThreshold ? Level.UNCERTAIN : Level.NONE;
    }

    public double sureThreshold() {
        return sureThreshold;
    }

    public double uncertainThreshold() {
        return uncertainThreshold;
    }

    /**
     * @param listId nur Suchbasen dieser Liste (null = alle)
     * @param force  auch bereits gesuchte erneut suchen (fuer die Kalibrierung)
     */
    public Summary run(Long listId, boolean force) {
        linker.linkUnlinkedEntries();
        long serviceId = repo.musicServiceId(SPOTIFY)
                .orElseThrow(() -> new IllegalStateException("Dienst SPOTIFY fehlt oder ist deaktiviert"));
        List<SearchBasis> bases = repo.basesToSearch(serviceId, listId, force);
        if (bases.isEmpty()) {
            return new Summary(0, 0, 0, 0, 0, false);
        }
        String token = spotify.accessToken();   // wirft, wenn kein Konto verbunden

        int sure = 0, uncertain = 0, none = 0, errors = 0;
        boolean rateLimited = false;
        int searched = 0;
        for (SearchBasis b : bases) {
            searched++;
            try {
                Double best = searchOne(serviceId, token, b);
                switch (level(best, null)) {
                    case SURE -> sure++;
                    case UNCERTAIN -> uncertain++;
                    default -> none++;
                }
            } catch (SpotifyApiException e) {
                errors++;
                repo.insertSearch(b.id(), serviceId, terms(b)[0], 0, null, e.getMessage());
                if (e.status() == 429) {
                    rateLimited = true;
                    log.warn("Spotify-Rate-Limit erreicht nach {} Suchen – Abbruch", searched);
                    break;
                }
            }
        }
        Summary s = new Summary(searched, sure, uncertain, none, errors, rateLimited);
        log.info("Matching Spotify: {}", s.text());
        return s;
    }

    /** Sucht eine Basis (streng, dann frei), bewertet, speichert. @return bester Score oder null */
    private Double searchOne(long serviceId, String token, SearchBasis b) {
        String[] queries = terms(b);
        String usedQuery = queries[0];
        List<Track> tracks = api.searchTracks(token, queries[0], LIMIT);
        if (tracks.isEmpty()) {
            usedQuery = queries[1];
            tracks = api.searchTracks(token, queries[1], LIMIT);
        }

        // gleiche Track-ID nur einmal, dann nach Score sortieren
        Map<String, Track> unique = new LinkedHashMap<>();
        tracks.forEach(t -> unique.putIfAbsent(t.id(), t));
        List<ResultRow> rows = new ArrayList<>();
        for (Track t : unique.values()) {
            double score = MatchScorer.score(b.searchArtist(), b.searchTitle(), b.firstSeen(),
                    t.name(), t.artists(), t.releaseDate());
            rows.add(new ResultRow(0, score, t.id(), t.name(), String.join(", ", t.artists()),
                    t.album(), t.releaseDate(), t.isrc()));
        }
        rows.sort(Comparator.comparingDouble(ResultRow::score).reversed());

        Double best = rows.isEmpty() ? null : rows.get(0).score();
        long searchId = repo.insertSearch(b.id(), serviceId, usedQuery, rows.size(), best, null);
        for (int i = 0; i < rows.size(); i++) {
            ResultRow r = rows.get(i);
            repo.insertResult(searchId, new ResultRow(i + 1, r.score(), r.externalId(), r.songTitle(),
                    r.artists(), r.album(), r.releaseDate(), r.isrc()));
        }
        return best;
    }

    /** [streng, frei]: track:"…" artist:"…" bzw. Titel + Artist als Freitext. */
    static String[] terms(SearchBasis b) {
        String title = b.searchTitle().replace("\"", "");
        String artist = b.searchArtist().replace("\"", "");
        return new String[]{
                "track:\"" + title + "\" artist:\"" + artist + "\"",
                title + " " + artist
        };
    }

}
