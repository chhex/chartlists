package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Site;
import ch.chris.chartlists.chart.SiteRepository;
import ch.chris.chartlists.list.ChartListRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

/** Seite eines Anbieters: seine Charts, Playlists und alle Listen. */
@Controller
public class SiteController {

    private final SiteRepository sites;
    private final SiteOverview overview;
    private final ChartListRepository lists;

    public SiteController(SiteRepository sites, SiteOverview overview, ChartListRepository lists) {
        this.sites = sites;
        this.overview = overview;
        this.lists = lists;
    }

    @GetMapping("/sites/{id}")
    public String site(@PathVariable long id, Model model) {
        Site site = sites.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Anbieter " + id + " nicht gefunden"));
        model.addAttribute("view", overview.of(site));
        model.addAttribute("lists", lists.findBySite(id));
        model.addAttribute("activeSiteId", id);
        return "site";
    }

    /** Die fruehere Seite "Listen" lebt in den Anbieter-Seiten weiter. */
    @GetMapping("/lists")
    public String lists() {
        return "redirect:/";
    }
}
