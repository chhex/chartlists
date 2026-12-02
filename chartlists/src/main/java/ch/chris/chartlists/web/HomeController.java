package ch.chris.chartlists.web;

import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.source.ScrapeService;
import ch.chris.chartlists.source.ScrapeService.Outcome;
import ch.chris.chartlists.source.ScrapeService.ScrapeResult;
import ch.chris.chartlists.source.SourceRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Startseite: Systemstatus, Quellen mit "jetzt scrapen"-Button, neueste Listen.
 */
@Controller
public class HomeController {

    private static final Logger log = LoggerFactory.getLogger(HomeController.class);
    private static final DateTimeFormatter BUILD_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Zurich"));
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final JdbcTemplate jdbc;
    private final ObjectProvider<Flyway> flyway;
    private final ObjectProvider<BuildProperties> buildProperties;
    private final SourceRepository sources;
    private final ChartListRepository lists;
    private final ScrapeService scrapeService;

    public HomeController(JdbcTemplate jdbc,
                          ObjectProvider<Flyway> flyway,
                          ObjectProvider<BuildProperties> buildProperties,
                          SourceRepository sources,
                          ChartListRepository lists,
                          ScrapeService scrapeService) {
        this.jdbc = jdbc;
        this.flyway = flyway;
        this.buildProperties = buildProperties;
        this.sources = sources;
        this.lists = lists;
        this.scrapeService = scrapeService;
    }

    @GetMapping("/")
    public String home(Model model) {
        addStatus(model);
        model.addAttribute("sources", sources.findAll());
        model.addAttribute("recentLists", lists.findRecent(10));
        return "home";
    }

    @PostMapping("/sources/{code}/scrape")
    public String scrape(@PathVariable String code, RedirectAttributes redirect) {
        try {
            ScrapeResult r = scrapeService.scrape(code);
            String date = DATE.format(r.chartDate());
            if (r.outcome() == Outcome.CREATED) {
                redirect.addFlashAttribute("success",
                        "Liste vom " + date + " mit " + r.entryCount() + " Einträgen gespeichert.");
            } else {
                redirect.addFlashAttribute("info",
                        "Liste vom " + date + " ist bereits vorhanden – nichts gespeichert.");
            }
        } catch (Exception e) {
            log.warn("Scrape {} fehlgeschlagen", code, e);
            redirect.addFlashAttribute("error", "Scrape fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/";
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
