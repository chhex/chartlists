package ch.chris.chartlists.web;

import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.spotify.SpotifyService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Startseite: Charts, neueste Listen, Systemstatus. Scrapen geschieht ueber die Tasks-Seite.
 */
@Controller
public class HomeController {

    private static final DateTimeFormatter BUILD_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Zurich"));

    private final JdbcTemplate jdbc;
    private final ObjectProvider<Flyway> flyway;
    private final ObjectProvider<BuildProperties> buildProperties;
    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final SpotifyService spotify;
    private final MatchRepository matches;
    private final PlaylistRepository playlists;

    public HomeController(JdbcTemplate jdbc,
                          ObjectProvider<Flyway> flyway,
                          ObjectProvider<BuildProperties> buildProperties,
                          ChartRepository charts,
                          ChartListRepository lists,
                          SpotifyService spotify,
                          MatchRepository matches,
                          PlaylistRepository playlists) {
        this.jdbc = jdbc;
        this.flyway = flyway;
        this.buildProperties = buildProperties;
        this.charts = charts;
        this.lists = lists;
        this.spotify = spotify;
        this.matches = matches;
        this.playlists = playlists;
    }

    @GetMapping("/")
    public String home(Model model) {
        addStatus(model);
        model.addAttribute("charts", charts.findAll());
        model.addAttribute("recentLists", lists.findRecent(10));
        model.addAttribute("spotifyConfigured", spotify.configured());
        model.addAttribute("spotifyConnected", spotify.account().isPresent());
        model.addAttribute("playlists", matches.musicServiceId(MatchService.SPOTIFY)
                .map(playlists::targets).orElse(java.util.List.of()));
        return "home";
    }

    private void addStatus(Model model) {
        BuildProperties build = buildProperties.getIfAvailable();
        model.addAttribute("version", build != null ? build.getVersion() : "dev");
        model.addAttribute("buildTime", build != null && build.getTime() != null
                ? BUILD_TIME_FORMAT.format(build.getTime())
                : "–");

        try {
            String dbVersion = jdbc.queryForObject("SELECT version()", String.class);
            String dbUser = jdbc.queryForObject("SELECT current_user", String.class);
            model.addAttribute("dbOk", true);
            model.addAttribute("dbInfo", dbVersion);
            model.addAttribute("dbUser", dbUser);
        } catch (Exception e) {
            model.addAttribute("dbOk", false);
            model.addAttribute("dbInfo", e.getMessage());
        }

        Flyway fw = flyway.getIfAvailable();
        MigrationInfo current = fw != null ? fw.info().current() : null;
        model.addAttribute("flywayVersion",
                current != null ? current.getVersion() + " – " + current.getDescription() : "keine");
    }

}
