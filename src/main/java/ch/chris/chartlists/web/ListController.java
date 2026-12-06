package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.list.ChartEntry;
import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchRepository.MatchRow;
import ch.chris.chartlists.match.MatchRepository.MatchStatus;
import ch.chris.chartlists.match.MatchRepository.SearchRow;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.match.MatchService.Level;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.playlist.PlaylistWriter;
import ch.chris.chartlists.spotify.SpotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Controller
public class ListController {

    private static final Logger log = LoggerFactory.getLogger(ListController.class);

    private final ChartListRepository lists;
    private final ChartRepository charts;
    private final MatchRepository matches;
    private final MatchService matchService;
    private final SpotifyService spotify;
    private final PlaylistRepository playlists;
    private final PlaylistWriter playlistWriter;
    private final boolean allowDelete;

    public ListController(ChartListRepository lists,
                          ChartRepository charts,
                          MatchRepository matches,
                          MatchService matchService,
                          SpotifyService spotify,
                          PlaylistRepository playlists,
                          PlaylistWriter playlistWriter,
                          @Value("${app.dev.allow-delete:false}") boolean allowDelete) {
        this.lists = lists;
        this.charts = charts;
        this.matches = matches;
        this.matchService = matchService;
        this.spotify = spotify;
        this.playlists = playlists;
        this.playlistWriter = playlistWriter;
        this.allowDelete = allowDelete;
    }

    @GetMapping("/lists")
    public String all(Model model) {
        model.addAttribute("lists", lists.findAll());
        return "lists";
    }

    @GetMapping("/lists/{id}")
    public String detail(@PathVariable long id, Model model) {
        ChartList list = lists.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Liste " + id + " nicht gefunden"));
        List<ChartEntry> entries = lists.findEntries(id);
        model.addAttribute("list", list);
        model.addAttribute("entries", entries);
        String periodicity = list.chartId() == null ? null
                : charts.findById(list.chartId()).map(Chart::periodicity).orElse(null);
        model.addAttribute("cols", EntryColumns.of(entries, periodicity));
        model.addAttribute("allowDelete", allowDelete);
        addMatches(entries, model);
        addPlaylist(list, model);
        return "list-detail";
    }

    /** Die rollende Playlist der Chart; schreiben nur von der aktuellen (neuesten) Liste aus. */
    private void addPlaylist(ChartList list, Model model) {
        if (list.chartId() == null) {
            return;
        }
        matches.musicServiceId(MatchService.SPOTIFY).ifPresent(serviceId -> {
            playlists.target(list.chartId(), serviceId).ifPresent(t -> model.addAttribute("playlist", t));
            boolean current = playlists.currentList(list.chartId())
                    .map(c -> c.id() == list.id()).orElse(false);
            model.addAttribute("isCurrentList", current);
        });
    }

    @PostMapping("/lists/{id}/playlist")
    public String writePlaylist(@PathVariable long id, RedirectAttributes redirect) {
        ChartList list = lists.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Liste " + id + " nicht gefunden"));
        boolean current = list.chartId() != null && playlists.currentList(list.chartId())
                .map(c -> c.id() == id).orElse(false);
        if (!current) {
            redirect.addFlashAttribute("error",
                    "Nur die aktuelle Liste einer Chart wird in die Playlist geschrieben – sonst würde die Playlist zurückgedreht.");
            return "redirect:/lists/" + id;
        }
        try {
            PlaylistWriter.ChartResult r = playlistWriter.writeChart(list.chartId());
            redirect.addFlashAttribute(r.outcome() == PlaylistWriter.Outcome.FAILED ? "error" : "success",
                    "Playlist " + r.text());
        } catch (Exception e) {
            log.warn("Playlist fuer Liste {} schreiben fehlgeschlagen", id, e);
            redirect.addFlashAttribute("error", "Playlist schreiben fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/lists/" + id;
    }

    /** Schritt 5: alle Suchbasen dieser Liste (erneut) in Spotify suchen - fuer die Kalibrierung. */
    @PostMapping("/lists/{id}/match")
    public String match(@PathVariable long id, RedirectAttributes redirect) {
        try {
            MatchService.Summary s = matchService.run(id, true);
            redirect.addFlashAttribute("success", "Matching: " + s.text());
        } catch (Exception e) {
            log.warn("Matching fuer Liste {} fehlgeschlagen", id, e);
            redirect.addFlashAttribute("error", "Matching fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/lists/" + id;
    }

    /** Pro Eintrag (Key = Eintrags-ID) das Such-Ergebnis plus Zaehler fuer die Zusammenfassung. */
    private void addMatches(List<ChartEntry> entries, Model model) {
        Map<Long, EntryMatch> byEntry = new HashMap<>();
        Map<Level, Integer> counts = new EnumMap<>(Level.class);
        for (Level l : Level.values()) {
            counts.put(l, 0);
        }
        Map<MatchStatus, Integer> statusCounts = new EnumMap<>(MatchStatus.class);
        for (MatchStatus st : MatchStatus.values()) {
            statusCounts.put(st, 0);
        }
        Long serviceId = matches.musicServiceId(MatchService.SPOTIFY).orElse(null);
        if (serviceId != null) {
            String template = matches.trackUrlTemplate(serviceId);
            List<Long> basisIds = entries.stream().map(ChartEntry::searchBasisId).filter(Objects::nonNull)
                    .distinct().toList();
            Map<Long, SearchRow> searches = matches.latestSearches(serviceId, basisIds);
            Map<Long, MatchRow> current = matches.matches(serviceId, basisIds);
            for (ChartEntry e : entries) {
                SearchRow s = e.searchBasisId() == null ? null : searches.get(e.searchBasisId());
                MatchRow m = e.searchBasisId() == null ? null : current.get(e.searchBasisId());
                Level level = s == null ? Level.NOT_SEARCHED : matchService.level(s.bestScore(), s.errorMessage());
                byEntry.put(e.id(), new EntryMatch(level, s, m, template));
                counts.merge(level, 1, Integer::sum);
                if (m != null) {
                    statusCounts.merge(m.status(), 1, Integer::sum);
                }
            }
        }
        model.addAttribute("matches", byEntry);
        model.addAttribute("countSure", counts.get(Level.SURE));
        model.addAttribute("countUncertain", counts.get(Level.UNCERTAIN));
        model.addAttribute("countNone", counts.get(Level.NONE) + counts.get(Level.ERROR));
        model.addAttribute("countNotSearched", counts.get(Level.NOT_SEARCHED));
        model.addAttribute("countAuto", statusCounts.get(MatchStatus.AUTO));
        model.addAttribute("countConfirmed",
                statusCounts.get(MatchStatus.APPROVED) + statusCounts.get(MatchStatus.MANUAL_LINK));
        model.addAttribute("countOpen", statusCounts.get(MatchStatus.OPEN) + statusCounts.get(MatchStatus.ERROR));
        model.addAttribute("spotifyConnected", spotify.account().isPresent());
        model.addAttribute("thresholdSure", EntryMatch.score(matchService.sureThreshold()));
        model.addAttribute("thresholdUncertain", EntryMatch.score(matchService.uncertainThreshold()));
    }

    /** Entwicklungsphase: ganze Liste loeschen. Abschaltbar per app.dev.allow-delete=false. */
    @PostMapping("/lists/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes redirect) {
        if (!allowDelete) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Löschen ist deaktiviert");
        }
        String title = lists.findById(id).map(ChartList::title).orElse("Liste " + id);
        if (lists.delete(id)) {
            log.info("Liste '{}' (id={}) geloescht", title, id);
            redirect.addFlashAttribute("success", "„" + title + "“ gelöscht.");
        } else {
            redirect.addFlashAttribute("info", "Liste " + id + " gab es nicht (mehr).");
        }
        return "redirect:/";
    }

}
