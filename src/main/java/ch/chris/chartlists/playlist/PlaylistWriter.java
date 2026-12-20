package ch.chris.chartlists.playlist;

import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistRepository.CurrentList;
import ch.chris.chartlists.playlist.PlaylistRepository.Target;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.SpotifyApiException;
import ch.chris.chartlists.spotify.SpotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Locale;

/**
 * Schreibt pro Chart die rollende Spotify-Playlist: Inhalt = gueltige Matches der aktuellen Liste in
 * Chart-Reihenfolge, Name mit Chart-Datum, Beschreibung mit Quelle und Anzahl Songs.
 * Geschrieben wird nur, wenn sich Liste oder Tracks seit dem letzten Mal geaendert haben (ausser force).
 * Sichtbarkeit: IS_PUBLIC gilt nur beim Anlegen; danach bestimmt Spotify (dort umstellen).
 */
@Service
public class PlaylistWriter {

    private static final Logger log = LoggerFactory.getLogger(PlaylistWriter.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    static final int MAX_DESCRIPTION = 300;

    public enum Outcome { CREATED, WRITTEN, UNCHANGED, NO_LIST, DISABLED, FAILED }

    public record ChartResult(String chartName, Outcome outcome, int trackCount, int entryCount, String error) {
        public String text() {
            return chartName + ": " + switch (outcome) {
                case CREATED -> "created, " + trackCount + " of " + entryCount + " songs";
                case WRITTEN -> "written, " + trackCount + " of " + entryCount + " songs";
                case UNCHANGED -> "unchanged";
                case NO_LIST -> "no list yet";
                case DISABLED -> "disabled";
                case FAILED -> "error – " + error;
            };
        }
    }

    public record Summary(List<ChartResult> results) {
        public boolean failed() {
            return results.stream().anyMatch(r -> r.outcome() == Outcome.FAILED);
        }

        public String text() {
            return String.join(" · ", results.stream().map(ChartResult::text).toList());
        }
    }

    private final PlaylistRepository repo;
    private final MatchService matchService;
    private final SpotifyApi api;
    private final SpotifyService spotify;

    public PlaylistWriter(PlaylistRepository repo, MatchService matchService, SpotifyApi api, SpotifyService spotify) {
        this.repo = repo;
        this.matchService = matchService;
        this.api = api;
        this.spotify = spotify;
    }

    /**
     * All charts (task). Each playlist is written with the token of the account that owns it; playlists
     * without an owner yet are created in the default account. Errors of one chart or account do not stop
     * the others.
     */
    public synchronized Summary writeAll() {
        long serviceId = matchService.spotifyServiceId();
        Tokens tokens = new Tokens();
        List<ChartResult> results = new ArrayList<>();
        for (Target t : repo.targets(serviceId)) {
            results.add(t.enabled()
                    ? write(t, tokens, false)
                    : new ChartResult(t.chartName(), Outcome.DISABLED, 0, 0, null));
        }
        Summary s = new Summary(results);
        log.info("Playlists Spotify: {}", s.text());
        return s;
    }

    /** One chart, even if nothing changed (button in the list view, after reassigning or adopting). */
    public synchronized ChartResult writeChart(long chartId) {
        long serviceId = matchService.spotifyServiceId();
        Target t = repo.target(chartId, serviceId)
                .orElseThrow(() -> new IllegalStateException("No playlist is set up for this chart"));
        return write(t, new Tokens(), true);
    }

    /**
     * Event-driven write (new list scraped, match approved): only charts whose playlist already exists or has
     * an owner assigned – a brand-new playlist is never created as a side effect in the default account.
     * Writes only if something changed. Empty if there was nothing to do.
     */
    public synchronized Optional<ChartResult> writeIfReady(long chartId) {
        long serviceId = matchService.spotifyServiceId();
        Target t = repo.target(chartId, serviceId).orElse(null);
        if (t == null || !t.enabled() || (t.externalId() == null && t.accountId() == null)) {
            return Optional.empty();
        }
        return Optional.of(write(t, new Tokens(), false));
    }

    /**
     * Embargoed lists whose release time has come: write their playlists, creating them if necessary
     * (the playlist of an import-only chart such as a year-end list doesn't exist before). A failed write
     * is tried again on the next run.
     */
    public synchronized List<ChartResult> writeReleased() {
        long serviceId = matchService.spotifyServiceId();
        Tokens tokens = new Tokens();
        List<ChartResult> results = new ArrayList<>();
        for (long chartId : repo.chartsWithNewlyReleasedList(serviceId)) {
            repo.target(chartId, serviceId).ifPresent(t -> results.add(write(t, tokens, false)));
        }
        if (!results.isEmpty()) {
            log.info("Released lists: {}", new Summary(results).text());
        }
        return results;
    }

    /** After a match changed (approve, link, correct, reset): rewrite the playlists whose current list has it. */
    public List<ChartResult> afterMatchChange(long basisId) {
        List<ChartResult> results = new ArrayList<>();
        for (long chartId : repo.chartsWithBasisInCurrentList(basisId)) {
            writeIfReady(chartId).ifPresent(results::add);
        }
        return results;
    }

    /** Access tokens per account for one run (refresh at most once per account). */
    private final class Tokens {
        private final Map<Long, String> byAccount = new HashMap<>();
        private Long defaultId;

        long owner(Target t) {
            if (t.accountId() != null) {
                return t.accountId();
            }
            if (defaultId == null) {
                defaultId = spotify.account()
                        .orElseThrow(() -> new IllegalStateException("No Spotify account connected")).id();
            }
            return defaultId;
        }

        String token(long accountId) {
            return byAccount.computeIfAbsent(accountId, id -> spotify.accessToken(id));
        }
    }

    private ChartResult write(Target t, Tokens tokens, boolean force) {
        CurrentList list = repo.currentList(t.chartId(), t.maxRank()).orElse(null);
        if (list == null) {
            return new ChartResult(t.chartName(), Outcome.NO_LIST, 0, 0, null);
        }
        List<String> trackIds = repo.validTrackIds(list.id(), t.serviceId(), t.maxRank());
        boolean unchanged = t.externalId() != null
                && Long.valueOf(list.id()).equals(t.lastChartListId())
                && String.join(",", trackIds).equals(t.lastTrackIds());
        if (unchanged && !force) {
            return new ChartResult(t.chartName(), Outcome.UNCHANGED, trackIds.size(), list.entryCount(), null);
        }

        String name = name(t.chartName(), t.periodicity(), list);
        String description = description(t, list, trackIds.size());
        long accountId;
        String token;
        try {
            accountId = tokens.owner(t);
            token = tokens.token(accountId);
        } catch (RuntimeException e) {
            log.warn("Playlist {}: no usable Spotify account", t.chartName(), e);
            return new ChartResult(t.chartName(), Outcome.FAILED, 0, list.entryCount(), e.getMessage());
        }
        try {
            boolean created = false;
            String playlistId = t.externalId();
            if (playlistId != null) {
                try {
                    api.updatePlaylistDetails(token, playlistId, name, description);
                    api.replacePlaylistItems(token, playlistId, trackIds);
                } catch (SpotifyApiException e) {
                    if (e.status() != 404) {
                        throw e;
                    }
                    log.info("Playlist {} von {} nicht mehr gefunden – lege neu an", playlistId, t.chartName());
                    playlistId = null;
                }
            }
            if (playlistId == null) {
                playlistId = api.createPlaylist(token, name, description, t.isPublic()).id();
                repo.setExternalId(t.id(), playlistId, accountId);
                api.replacePlaylistItems(token, playlistId, trackIds);
                created = true;
            }
            repo.written(t.id(), list.id(), trackIds);
            return new ChartResult(t.chartName(), created ? Outcome.CREATED : Outcome.WRITTEN,
                    trackIds.size(), list.entryCount(), null);
        } catch (SpotifyApiException e) {
            log.warn("Playlist {} schreiben fehlgeschlagen", t.chartName(), e);
            return new ChartResult(t.chartName(), Outcome.FAILED, 0, list.entryCount(), e.getMessage());
        }
    }

    /**
     * Weekly with date ("· 27.11.2026"), monthly with month ("· November 2026"), yearly with year ("· 2026"),
     * one-off just the chart name.
     */
    static String name(String chartName, String periodicity, CurrentList list) {
        if ("ONE_OFF".equals(periodicity)) {
            return chartName;
        }
        if ("YEARLY".equals(periodicity)) {
            return chartName + " · " + list.chartDate().getYear();
        }
        DateTimeFormatter f = "MONTHLY".equals(periodicity) ? MONTH : DATE;
        return chartName + " · " + f.format(list.chartDate());
    }

    /** "bluegrasstoday.com · <Titel der Website> (<URL>) · inoffiziell, automatisch erstellt · 47 von 50 Songs" */
    static String description(Target t, CurrentList list, int trackCount) {
        String site = site(t.chartUrl());
        String title = list.title() == null || list.title().isBlank() ? t.chartName() : list.title().trim();
        String url = t.chartUrl() == null ? "" : " (" + t.chartUrl().replaceFirst("^https?://(www\\.)?", "") + ")";
        String tail = " · unofficial, generated automatically · " + trackCount + " of " + list.entryCount() + " songs";
        String head = (site == null ? "" : site + " · ") + title;
        String d = head + url + tail;
        if (d.length() > MAX_DESCRIPTION) {
            d = head + tail;   // URL opfern, bevor gekuerzt wird
        }
        return d.length() > MAX_DESCRIPTION ? d.substring(0, MAX_DESCRIPTION - 1) + "…" : d;
    }

    static String site(String url) {
        try {
            String host = url == null ? null : URI.create(url).getHost();
            return host == null ? null : host.replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
