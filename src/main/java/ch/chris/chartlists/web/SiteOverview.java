package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.chart.Site;
import ch.chris.chartlists.chart.SiteRepository;
import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.playlist.PlaylistRepository.Target;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Baut die Anzeige pro Anbieter (Site): Charts mit neuester Liste und die Playlists. */
@Component
public class SiteOverview {

    /** Eine Chart mit ihrer neuesten Liste und ihrer Playlist (je null, wenn es keine gibt). */
    public record ChartRow(Chart chart, ChartList latest, Target playlist) {
    }

    public record SiteView(Site site, List<ChartRow> charts) {
    }

    private final SiteRepository sites;
    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final MatchRepository matches;
    private final PlaylistRepository playlists;

    public SiteOverview(SiteRepository sites, ChartRepository charts, ChartListRepository lists,
                        MatchRepository matches, PlaylistRepository playlists) {
        this.sites = sites;
        this.charts = charts;
        this.lists = lists;
        this.matches = matches;
        this.playlists = playlists;
    }

    public List<SiteView> all() {
        Map<Long, ChartList> latest = lists.latestPerChart();
        List<Target> targets = targets();
        return sites.findWithCharts().stream().map(s -> view(s, latest, targets)).toList();
    }

    public SiteView of(Site site) {
        return view(site, lists.latestPerChart(), targets());
    }

    private List<Target> targets() {
        return matches.musicServiceId(MatchService.SPOTIFY).map(playlists::targets).orElse(List.of());
    }

    private SiteView view(Site site, Map<Long, ChartList> latest, List<Target> targets) {
        Map<Long, Target> byChart = targets.stream()
                .collect(Collectors.toMap(Target::chartId, t -> t, (a, b) -> a));
        return new SiteView(site, charts.findBySite(site.id()).stream()
                .map(c -> new ChartRow(c, latest.get(c.id()), byChart.get(c.id())))
                .toList());
    }
}
