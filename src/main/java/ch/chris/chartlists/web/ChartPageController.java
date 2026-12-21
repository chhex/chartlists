package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.list.ChartEntry;
import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchRepository.MatchRow;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.playlist.PlaylistRepository.Target;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Chart page with a play button per entry: the next step after the playlist, rendered live from the newest
 * released list and the current matches – so it is always as up to date as the playlist (approvals and
 * corrections included) and respects an embargo. One Spotify player on top (iFrame API); a row's button loads
 * that track into it.
 */
@Controller
public class ChartPageController {

    /** One row of the page; trackUri null = not (yet) found on Spotify. */
    public record Row(String rank, String previous, Movement movement, String artist, String title, String label,
                      String trackUri) {
    }

    public enum Movement { UP, DOWN, SAME, NEW, NONE }

    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final MatchRepository matches;
    private final PlaylistRepository playlists;

    public ChartPageController(ChartRepository charts, ChartListRepository lists, MatchRepository matches,
                               PlaylistRepository playlists) {
        this.charts = charts;
        this.lists = lists;
        this.matches = matches;
        this.playlists = playlists;
    }

    @GetMapping("/charts/{code}/page")
    public String page(@PathVariable String code, Model model) {
        Chart chart = charts.findByCode(code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Chart " + code + " not found"));
        long serviceId = matches.musicServiceId(MatchService.SPOTIFY)
                .orElseThrow(() -> new IllegalStateException("Music service SPOTIFY missing"));
        Optional<Target> target = playlists.target(chart.id(), serviceId);
        Integer maxRank = target.map(Target::maxRank).orElse(null);

        model.addAttribute("chart", chart);
        Optional<ChartList> list = playlists.currentList(chart.id(), maxRank).flatMap(c -> lists.findById(c.id()));
        if (list.isEmpty()) {
            return "chart-page";
        }
        List<ChartEntry> entries = lists.findEntries(list.get().id()).stream()
                .filter(e -> maxRank == null || e.currentRank() == null || e.currentRank() <= maxRank)
                .toList();
        List<Long> basisIds = entries.stream().map(ChartEntry::searchBasisId).filter(Objects::nonNull)
                .distinct().toList();
        Map<Long, MatchRow> current = matches.matches(serviceId, basisIds);
        List<Row> rows = entries.stream().map(e -> row(e, current.get(e.searchBasisId()))).toList();

        String playlistId = target.map(Target::externalId).orElse(null);
        String startUri = playlistId != null ? "spotify:playlist:" + playlistId
                : rows.stream().map(Row::trackUri).filter(Objects::nonNull).findFirst().orElse(null);

        model.addAttribute("list", list.get());
        model.addAttribute("rows", rows);
        model.addAttribute("cols", EntryColumns.of(entries, chart.periodicity()));
        model.addAttribute("startUri", startUri);
        model.addAttribute("playlistUrl", target.map(Target::url).orElse(null));
        model.addAttribute("found", rows.stream().filter(r -> r.trackUri() != null).count());
        return "chart-page";
    }

    static Row row(ChartEntry e, MatchRow m) {
        String uri = m != null && m.status().valid() && m.externalId() != null ? "spotify:track:" + m.externalId() : null;
        return new Row(e.currentRankDisplay(), e.previousPeriodRank(), movement(e.currentRank(), e.previousPeriodRank()),
                e.artist(), e.songTitle(), e.label(), uri);
    }

    /** Compared with the previous period: a number moves, "NEW"/"-"/empty is new, other text (e.g. "RE") none. */
    static Movement movement(Integer rank, String previous) {
        if (rank == null) {
            return Movement.NONE;
        }
        String p = previous == null ? "" : previous.trim().replace("*", "");
        if (p.isEmpty() || p.equals("-") || p.equalsIgnoreCase("NEW") || p.equalsIgnoreCase("DEBUT")) {
            return Movement.NEW;
        }
        if (!p.matches("\\d+")) {
            return Movement.NONE;
        }
        int before = Integer.parseInt(p);
        return before > rank ? Movement.UP : before < rank ? Movement.DOWN : Movement.SAME;
    }
}
