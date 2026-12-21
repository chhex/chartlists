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
import ch.chris.chartlists.importer.ChartInputJson.Mode;
import ch.chris.chartlists.importer.ListImportService.ImportRequest;
import ch.chris.chartlists.importer.ListImportService.ImportResult;
import ch.chris.chartlists.importer.ListImportService.Outcome;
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
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate chartDate,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate releaseDate,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime releaseTime,
                             @RequestParam(defaultValue = "America/Chicago") String zone,
                             @RequestParam(defaultValue = "NEW") Mode mode,
                             RedirectAttributes redirect) {
        chart(id);
        String back = "redirect:/charts/" + id + "/import";
        try {
            ZonedDateTime release = releaseAt(releaseDate, releaseTime, zone);
            ImportRequest request = new ImportRequest(id, chartDate,
                    release == null ? null : release.toOffsetDateTime(), mode, false);
            return done(importer.importList(request, file.getOriginalFilename(), bytes(file)), zone, redirect);
        } catch (ImportException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return back;
        }
    }

    /** Import of a JSON file that names its own chart – the chart may be created from the file. */
    @GetMapping("/import")
    public String jsonForm(Model model) {
        return "import-json";
    }

    @PostMapping("/import")
    public String importJson(@RequestParam("file") MultipartFile file,
                             @RequestParam(defaultValue = "NEW") Mode mode,
                             @RequestParam(defaultValue = "false") boolean createChart,
                             RedirectAttributes redirect) {
        try {
            byte[] content = bytes(file);
            if (!ChartInputJson.looksLikeJson(content)) {
                throw new ImportException("This page takes JSON files in the chartlists input format. Import "
                        + "spreadsheets and CSV files from the chart's import page.");
            }
            ImportRequest request = new ImportRequest(null, null, null, mode, createChart);
            return done(importer.importList(request, file.getOriginalFilename(), content),
                    ListImportService.DEFAULT_ZONE.getId(), redirect);
        } catch (ImportException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/import";
        }
    }

    private static byte[] bytes(MultipartFile file) {
        if (file.isEmpty()) {
            throw new ImportException("Please choose a file.");
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new ImportException("The file could not be read: " + e.getMessage());
        }
    }

    private String done(ImportResult r, String zone, RedirectAttributes redirect) {
        StringBuilder msg = new StringBuilder();
        if (r.chartCreated()) {
            msg.append("Chart ").append(r.chartCode()).append(" created (private playlist). ");
        }
        msg.append('"').append(r.title()).append("\" ");
        if (r.outcome() == Outcome.UNCHANGED) {
            msg.append("is unchanged – the file matches the stored list, nothing was done.");
        } else {
            msg.append(r.outcome() == Outcome.REPLACED ? "replaced" : "imported")
                    .append(" with ").append(r.entries()).append(" songs. ");
            ZoneId shownIn = ZONES.contains(zone) ? ZoneId.of(zone) : ListImportService.DEFAULT_ZONE;
            ZonedDateTime used = r.releaseAt() == null ? null : r.releaseAt().atZoneSameInstant(shownIn);
            msg.append(used == null || !used.toInstant().isAfter(clock.instant())
                    ? "Released right away."
                    : "Embargoed until " + RELEASE_DISPLAY.format(used) + " (" + used.getZone().getId() + ") – "
                    + "the playlist shows it from then on.");
            if (r.fromFile()) {
                msg.append(" Chart date ").append(r.chartDate()).append(" and release taken from the file.");
            }
            if (!r.followUp().isEmpty()) {
                msg.append(' ').append(r.followUp());
            }
        }
        r.warnings().forEach(w -> msg.append(' ').append(w));
        redirect.addFlashAttribute("success", msg.toString());
        return "redirect:/lists/" + r.listId();
    }

    /**
     * A stored list in the input format {@link ChartInputJson#FORMAT} – to correct and import it again, or as
     * an example for producing such a file.
     */
    @GetMapping(value = "/lists/{id}/input.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ObjectNode> inputJson(@PathVariable long id) {
        ChartList list = lists.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "List " + id + " not found"));
        Chart chart = list.chartId() == null ? null : charts.findById(list.chartId()).orElse(null);
        if (chart == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "List " + id + " belongs to no chart");
        }
        ObjectNode body = ChartInputJson.write(json, chart, list, lists.releaseAt(id).orElse(null),
                lists.findEntries(id));
        String filename = chart.code() + "-" + list.chartDate() + ".json";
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
