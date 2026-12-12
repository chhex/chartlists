package ch.chris.chartlists.web;

import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchRepository.MatchRow;
import ch.chris.chartlists.match.MatchRepository.SearchRow;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.match.MatchService.Level;
import ch.chris.chartlists.match.QueueRepository;
import ch.chris.chartlists.match.QueueRepository.QueueItem;
import ch.chris.chartlists.playlist.PlaylistWriter;
import ch.chris.chartlists.spotify.SpotifyLinks;
import ch.chris.chartlists.spotify.SpotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Approval-Queue und die Entscheide von Hand (aus der Queue und aus der Listen-Ansicht):
 * Kandidat bestaetigen, Link einfuegen, Suchbegriff korrigieren, zuruecksetzen, diese Woche nicht.
 */
@Controller
public class MatchController {

    private static final Logger log = LoggerFactory.getLogger(MatchController.class);

    /** Ruecksprung nur auf eigene Seiten (kein offener Redirect). */
    private static final Pattern BACK = Pattern.compile("^/(queue|lists/\\d+)(#e\\d+)?$");

    /** Ein Song in der Queue mit seinem Such-Ergebnis. */
    public record QueueView(QueueItem item, EntryMatch match) {
    }

    private final QueueRepository queue;
    private final MatchRepository matches;
    private final MatchService matchService;
    private final SpotifyService spotify;
    private final PlaylistWriter playlistWriter;

    public MatchController(QueueRepository queue, MatchRepository matches, MatchService matchService,
                           SpotifyService spotify,
                           PlaylistWriter playlistWriter) {
        this.queue = queue;
        this.matches = matches;
        this.matchService = matchService;
        this.spotify = spotify;
        this.playlistWriter = playlistWriter;
    }

    @GetMapping("/queue")
    public String queue(Model model) {
        List<QueueView> views = new ArrayList<>();
        matches.musicServiceId(MatchService.SPOTIFY).ifPresent(serviceId -> {
            List<QueueItem> items = queue.queue(serviceId);
            List<Long> ids = items.stream().map(QueueItem::basisId).toList();
            Map<Long, SearchRow> searches = matches.latestSearches(serviceId, ids);
            Map<Long, MatchRow> current = matches.matches(serviceId, ids);
            String template = matches.trackUrlTemplate(serviceId);
            for (QueueItem i : items) {
                SearchRow s = searches.get(i.basisId());
                Level level = s == null ? Level.NOT_SEARCHED : matchService.level(s.bestScore(), s.errorMessage());
                views.add(new QueueView(i, new EntryMatch(level, s, current.get(i.basisId()), template)));
            }
        });
        model.addAttribute("items", views);
        model.addAttribute("spotifyConnected", spotify.account().isPresent());
        return "queue";
    }

    @PostMapping("/matches/{basisId}/approve")
    public String approve(@PathVariable long basisId, @RequestParam long resultId,
                          @RequestParam(required = false) String back, RedirectAttributes redirect) {
        if (matches.approve(basisId, matchService.spotifyServiceId(), resultId)) {
            redirect.addFlashAttribute("success", "Kandidat übernommen ✔︎" + playlists(basisId));
        } else {
            redirect.addFlashAttribute("error", "Kandidat gehört nicht zu diesem Song");
        }
        return back(back);
    }

    @PostMapping("/matches/{basisId}/link")
    public String link(@PathVariable long basisId, @RequestParam String link,
                       @RequestParam(required = false) String back, RedirectAttributes redirect) {
        SpotifyLinks.trackId(link).ifPresentOrElse(id -> {
            matches.manualLink(basisId, matchService.spotifyServiceId(), id);
            redirect.addFlashAttribute("success", "Link übernommen ✔︎" + playlists(basisId));
        }, () -> redirect.addFlashAttribute("error",
                "Kein Spotify-Track-Link erkannt (erwartet: https://open.spotify.com/track/…)"));
        return back(back);
    }

    @PostMapping("/matches/{basisId}/correct")
    public String correct(@PathVariable long basisId, @RequestParam String artist, @RequestParam String title,
                          @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            Level level = matchService.correctAndSearch(basisId, artist, title);
            redirect.addFlashAttribute(level == Level.ERROR ? "error" : "success", switch (level) {
                case SURE -> "Neu gesucht: sicherer Treffer, automatisch übernommen ✔︎";
                case UNCERTAIN -> "Neu gesucht: unsicher – bitte Kandidat wählen";
                case ERROR -> "Neu gesucht: Suche fehlgeschlagen";
                default -> "Neu gesucht: nichts gefunden";
            } + (level == Level.SURE ? playlists(basisId) : ""));
        } catch (Exception e) {
            log.warn("Korrektur fuer Suchbasis {} fehlgeschlagen", basisId, e);
            redirect.addFlashAttribute("error", "Korrektur fehlgeschlagen: " + e.getMessage());
        }
        return back(back);
    }

    @PostMapping("/matches/{basisId}/reset")
    public String reset(@PathVariable long basisId, @RequestParam(required = false) String back,
                        RedirectAttributes redirect) {
        matches.reset(basisId, matchService.spotifyServiceId());
        redirect.addFlashAttribute("info", "Zurückgesetzt – der Song wartet in der Queue" + playlists(basisId));
        return back(back);
    }

    @PostMapping("/queue/{basisId}/skip")
    public String skip(@PathVariable long basisId, @RequestParam(required = false) String back,
                       RedirectAttributes redirect) {
        int n = queue.skip(basisId);
        redirect.addFlashAttribute("info", "Diese Woche nicht (" + n + (n == 1 ? " Eintrag)" : " Einträge)"));
        return back(back);
    }

    @PostMapping("/entries/{entryId}/unskip")
    public String unskip(@PathVariable long entryId, @RequestParam(required = false) String back,
                         RedirectAttributes redirect) {
        queue.unskip(entryId);
        redirect.addFlashAttribute("info", "Wieder in der Queue");
        return back(back);
    }

    /** Rewrite affected playlists right away; " · Playlist X: geschrieben, …" for the flash message. */
    private String playlists(long basisId) {
        try {
            List<PlaylistWriter.ChartResult> results = playlistWriter.afterMatchChange(basisId);
            return results.stream()
                    .filter(r -> r.outcome() != PlaylistWriter.Outcome.UNCHANGED)
                    .map(r -> " · Playlist " + r.text())
                    .reduce("", String::concat);
        } catch (Exception e) {
            log.warn("Writing playlists after change of basis {} failed", basisId, e);
            return " · Playlist nicht geschrieben: " + e.getMessage();
        }
    }

    static String back(String back) {
        return "redirect:" + (back != null && BACK.matcher(back).matches() ? back : "/queue");
    }
}
