package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.importer.ChartInputJson;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import ch.chris.chartlists.importer.ListImportService;
import ch.chris.chartlists.importer.ListImportService.ImportResult;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Import a chart list from a spreadsheet or CSV, optionally under embargo until a release time. */
@Controller
public class ImportController {

    /** Zones offered in the form; the release time is stored as an instant. */
    static final List<String> ZONES = List.of("America/Chicago", "Europe/Zurich", "UTC");
    private static final DateTimeFormatter RELEASE_DISPLAY =
            DateTimeFormatter.ofPattern("EEE dd.MM.yyyy HH:mm", Locale.ENGLISH);

    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final ListImportService importer;
    private final ObjectMapper json;
    private final Clock clock;

    public ImportController(ChartRepository charts, ChartListRepository lists, ListImportService importer,
                            ObjectMapper json) {
        this.charts = charts;
        this.lists = lists;
        this.importer = importer;
        this.json = json;
        this.clock = Clock.systemUTC();
    }

    private Chart chart(long id) {
        return charts.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Chart " + id + " not found"));
    }

    @GetMapping("/charts/{id}/import")
    public String form(@PathVariable long id, Model model) {
        Chart chart = chart(id);
        model.addAttribute("chart", chart);
        model.addAttribute("defaults", ListImportService.defaults(chart.periodicity(), ZonedDateTime.now(clock)));
        model.addAttribute("zones", ZONES);
        model.addAttribute("activeSiteId", chart.siteId());
        return "import";
    }

    @PostMapping("/charts/{id}/import")
    public String importList(@PathVariable long id,
                             @RequestParam("file") MultipartFile file,
                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate chartDate,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate releaseDate,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime releaseTime,
                             @RequestParam(defaultValue = "America/Chicago") String zone,
                             @RequestParam(defaultValue = "false") boolean replace,
                             RedirectAttributes redirect) {
        Chart chart = chart(id);
        String back = "redirect:/charts/" + id + "/import";
        try {
            if (file.isEmpty()) {
                throw new ImportException("Please choose a file.");
            }
            ZonedDateTime release = releaseAt(releaseDate, releaseTime, zone);
            OffsetDateTime releaseAt = release == null ? null : release.toOffsetDateTime();
            ImportResult r = importer.importList(id, chartDate, releaseAt, file.getOriginalFilename(),
                    file.getBytes(), replace);
            ZoneId shownIn = ZONES.contains(zone) ? ZoneId.of(zone) : ListImportService.DEFAULT_ZONE;
            ZonedDateTime used = r.releaseAt() == null ? null : r.releaseAt().atZoneSameInstant(shownIn);
            String when = used == null || !used.toInstant().isAfter(clock.instant())
                    ? "Released right away."
                    : "Embargoed until " + RELEASE_DISPLAY.format(used) + " (" + used.getZone().getId() + ") – "
                    + "the playlist shows it from then on.";
            String source = r.fromFile() ? " Chart date " + r.chartDate() + " and release taken from the file." : "";
            redirect.addFlashAttribute("success", "\"" + r.title() + "\" " + (r.replaced() ? "replaced" : "imported")
                    + " with " + r.entries() + " songs. " + when + source + " " + r.followUp());
            return "redirect:/lists/" + r.listId();
        } catch (ImportException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return back;
        } catch (IOException e) {
            redirect.addFlashAttribute("error", "The file could not be read: " + e.getMessage());
            return back;
        }
    }

    /**
     * A stored list in the input format {@link ChartInputJson#FORMAT} – to correct and import it again, or as
     * an example for producing such a file.
     */
    @GetMapping(value = "/lists/{id}/input.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ObjectNode> inputJson(@PathVariable long id) {
        ChartList list = lists.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "List " + id + " not found"));
        String code = list.chartId() == null ? null : charts.findById(list.chartId()).map(Chart::code).orElse(null);
        ObjectNode body = ChartInputJson.write(json, code, list.chartDate(), null, lists.findEntries(id));
        String filename = (code == null ? "list-" + id : code) + "-" + list.chartDate() + ".json";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    /** Release date and time in the chosen zone; no date = released right away. */
    static ZonedDateTime releaseAt(LocalDate date, LocalTime time, String zone) {
        if (date == null) {
            return null;
        }
        if (!ZONES.contains(zone)) {
            throw new ImportException("Unknown time zone " + zone + ".");
        }
        try {
            return ZonedDateTime.of(date, time == null ? ListImportService.DEFAULT_TIME : time, ZoneId.of(zone));
        } catch (DateTimeException e) {
            throw new ImportException("Invalid release time: " + e.getMessage());
        }
    }
}
