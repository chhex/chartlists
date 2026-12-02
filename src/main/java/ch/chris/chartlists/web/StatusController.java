package ch.chris.chartlists.web;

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
 * Schritt 1: Statusseite als Smoke-Test des Deployments.
 * Zeigt App-Version, DB-Erreichbarkeit (ueber den App-User) und den
 * aktuellen Flyway-Stand. Wird in Schritt 2 um die Listen-Ansicht ergaenzt.
 */
@Controller
public class StatusController {

    private static final DateTimeFormatter BUILD_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Zurich"));

    private final JdbcTemplate jdbc;
    private final ObjectProvider<Flyway> flyway;
    private final ObjectProvider<BuildProperties> buildProperties;

    public StatusController(JdbcTemplate jdbc,
                            ObjectProvider<Flyway> flyway,
                            ObjectProvider<BuildProperties> buildProperties) {
        this.jdbc = jdbc;
        this.flyway = flyway;
        this.buildProperties = buildProperties;
    }

    @GetMapping("/")
    public String status(Model model) {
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

        return "status";
    }

}
