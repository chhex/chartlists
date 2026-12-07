package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Site;
import ch.chris.chartlists.chart.SiteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

/** Anbieter fuer die Navigation auf jeder Seite - erweiterbar ueber die Tabelle SITE. */
@ControllerAdvice
public class NavAdvice {

    private static final Logger log = LoggerFactory.getLogger(NavAdvice.class);

    private final SiteRepository sites;

    public NavAdvice(SiteRepository sites) {
        this.sites = sites;
    }

    @ModelAttribute("navSites")
    public List<Site> navSites() {
        try {
            return sites.findWithCharts();
        } catch (Exception e) {
            log.debug("Anbieter fuer Navigation nicht verfuegbar: {}", e.getMessage());
            return List.of();   // Navigation darf nie an der DB scheitern
        }
    }
}
