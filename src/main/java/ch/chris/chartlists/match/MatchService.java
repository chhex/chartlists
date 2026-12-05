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
import java.util.regex.Pattern;

/**
 * Sucht Suchbasen in Spotify (Suchreihe), protokolliert die Treffer mit Score und fuehrt den
 * {@code SEARCH_MATCH} nach: sicher -> AUTO, sonst OPEN, Fehler -> ERROR (nur ohne bestehenden Match).
 * Von Hand Entschiedenes bleibt unangetastet. Schreibt nichts in Playlists.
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
                repo.insertSearch(b.id(), serviceId, queries(b).get(0), 0, null, e.getMessage());
                repo.matchError(b.id(), serviceId);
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

    /**
     * Suchbegriffe einer Basis korrigieren und sofort neu suchen. Der bisherige Match wird zuerst
     * zurueckgesetzt (OPEN) - wer korrigiert, will ein neues Ergebnis. Sicher -> AUTO, sonst bleibt OPEN.
     * @return Ampel der neuen Suche
     */
    public Level correctAndSearch(long basisId, String artist, String title) {
        if (artist == null || artist.isBlank() || title == null || title.isBlank()) {
            throw new IllegalArgumentException("Artist und Titel dürfen nicht leer sein");
        }
        long serviceId = spotifyServiceId();
        String token = spotify.accessToken();   // vor dem Aendern pruefen: ohne Konto keine Korrektur
        repo.correct(basisId, artist.trim(), title.trim());
        repo.reset(basisId, serviceId);
        SearchBasis b = repo.basis(basisId)
                .orElseThrow(() -> new IllegalArgumentException("Suchbasis " + basisId + " nicht gefunden"));
        try {
            return level(searchOne(serviceId, token, b), null);
        } catch (SpotifyApiException e) {
            repo.insertSearch(b.id(), serviceId, queries(b).get(0), 0, null, e.getMessage());
            return Level.ERROR;
        }
    }

    public long spotifyServiceId() {
        return repo.musicServiceId(SPOTIFY)
                .orElseThrow(() -> new IllegalStateException("Dienst SPOTIFY fehlt oder ist deaktiviert"));
    }

    /**
     * Sucht eine Basis mit einer Reihe von Abfragen (siehe {@link #queries}), bis ein Treffer
     * "sicher" ist. Die Treffer aller Versuche werden zusammengefuehrt, bewertet und die besten
     * {@value #LIMIT} gespeichert. Als Suchbegriff wird die Abfrage gespeichert, die den besten
     * Treffer geliefert hat. @return bester Score oder null
     */
    private Double searchOne(long serviceId, String token, SearchBasis b) {
        List<String> queries = queries(b);
        Map<String, ResultRow> byTrack = new LinkedHashMap<>();
        Map<String, String> foundBy = new LinkedHashMap<>();
        List<String> tried = new ArrayList<>();

        for (String q : queries) {
            tried.add(q);
            for (Track t : api.searchTracks(token, q, LIMIT)) {
                if (byTrack.containsKey(t.id())) {
                    continue;
                }
                double score = MatchScorer.score(b.searchArtist(), b.searchTitle(), b.firstSeen(),
                        t.name(), t.artists(), t.releaseDate());
                byTrack.put(t.id(), new ResultRow(null, 0, score, t.id(), t.name(), String.join(", ", t.artists()),
                        t.album(), t.releaseDate(), t.isrc()));
                foundBy.put(t.id(), q);
            }
            boolean sure = byTrack.values().stream().anyMatch(r -> r.score() >= sureThreshold);
            if (sure) {
                break;
            }
        }

        List<ResultRow> rows = new ArrayList<>(byTrack.values());
        rows.sort(Comparator.comparingDouble(ResultRow::score).reversed());
        if (rows.size() > LIMIT) {
            rows = new ArrayList<>(rows.subList(0, LIMIT));
        }

        Double best = rows.isEmpty() ? null : rows.get(0).score();
        String term = rows.isEmpty() ? String.join(" | ", tried) : foundBy.get(rows.get(0).externalId());
        long searchId = repo.insertSearch(b.id(), serviceId, term, rows.size(), best, null);
        long bestResultId = 0;
        for (int i = 0; i < rows.size(); i++) {
            ResultRow r = rows.get(i);
            long id = repo.insertResult(searchId, new ResultRow(null, i + 1, r.score(), r.externalId(), r.songTitle(),
                    r.artists(), r.album(), r.releaseDate(), r.isrc()));
            if (i == 0) {
                bestResultId = id;
            }
        }
        if (best != null && best >= sureThreshold) {
            repo.matchAuto(b.id(), serviceId, rows.get(0).externalId(), bestResultId);
        } else {
            repo.matchOpen(b.id(), serviceId);
        }
        return best;
    }

    private static final Pattern AND_WORD = Pattern.compile("\\s+and\\s+", Pattern.CASE_INSENSITIVE);

    /**
     * Suchreihe, abgebrochen sobald ein Treffer sicher ist:
     * <ol>
     *   <li>{@code track:"Titel" artist:"Artist"}</li>
     *   <li>falls der Artist "And" enthaelt: dasselbe mit "&amp;" (Chart "X And Y", Spotify "X &amp; Y")</li>
     *   <li>{@code track:"Titel"} allein - der Score prueft den Artist</li>
     *   <li>Titel und Artist als Freitext</li>
     * </ol>
     * Spotifys Feldfilter sind unzuverlaessig (artist: findet manchmal nichts), daher mehrere Versuche.
     */
    static List<String> queries(SearchBasis b) {
        String title = b.searchTitle().replace("\"", "");
        String artist = b.searchArtist().replace("\"", "");
        List<String> q = new ArrayList<>();
        q.add("track:\"" + title + "\" artist:\"" + artist + "\"");
        if (AND_WORD.matcher(artist).find()) {
            q.add("track:\"" + title + "\" artist:\"" + AND_WORD.matcher(artist).replaceAll(" & ") + "\"");
        }
        q.add("track:\"" + title + "\"");
        q.add(title + " " + artist);
        return q.stream().distinct().toList();
    }

}
