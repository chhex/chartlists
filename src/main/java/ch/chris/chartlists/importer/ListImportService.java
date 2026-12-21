package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.chart.ScrapeService;
import ch.chris.chartlists.chart.SiteRepository;
import ch.chris.chartlists.importer.ChartInputJson.ChartInfo;
import ch.chris.chartlists.importer.ChartInputJson.ChartInput;
import ch.chris.chartlists.importer.ChartInputJson.Edition;
import ch.chris.chartlists.importer.ChartInputJson.Mode;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.SearchBasisLinker;
import ch.chris.chartlists.task.TaskRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Imports a chart list from a file (see {@link ListFileReader}), optionally under embargo until a release time.
 * Matching starts right away, so the queue can be worked through before the release; the playlist only shows
 * the list from the release time on ({@link ReleaseWatcher}).
 */
@Service
public class ListImportService {

    private static final Logger log = LoggerFactory.getLogger(ListImportService.class);

    /** Bluegrass Today releases its charts on Friday 8 a.m. Central time. */
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("America/Chicago");
    public static final LocalTime DEFAULT_TIME = LocalTime.of(8, 0);

    /** What the form says; the file may override it (JSON). chartId null = take the chart from the file. */
    public record ImportRequest(Long chartId, LocalDate chartDate, OffsetDateTime releaseAt, Mode mode,
                                boolean createChart) {
    }

    public enum Outcome { CREATED, REPLACED, UNCHANGED }

    /**
     * @param listId       the stored list (also for UNCHANGED: the existing one)
     * @param chartDate    the date used (from a JSON file, if it says so; otherwise from the form)
     * @param releaseAt    the release used, null = right away
     * @param fromFile     date or release were taken from the file instead of the form
     * @param chartCreated the chart itself was created from the file's description
     * @param warnings     e.g. the file names the chart differently than the app
     */
    public record ImportResult(long listId, String chartCode, String title, int entries, Outcome outcome,
                               String followUp, LocalDate chartDate, OffsetDateTime releaseAt, boolean fromFile,
                               boolean chartCreated, List<String> warnings) {
    }

    /** Suggested values for the form. */
    public record Defaults(LocalDate chartDate, LocalDate releaseDate, LocalTime releaseTime, ZoneId zone) {
    }

    private final ChartRepository charts;
    private final SiteRepository sites;
    private final ChartListRepository lists;
    private final SearchBasisLinker linker;
    private final TaskRunner taskRunner;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public ListImportService(ChartRepository charts, SiteRepository sites, ChartListRepository lists,
                             SearchBasisLinker linker, TaskRunner taskRunner, TransactionTemplate tx, ObjectMapper json) {
        this.json = json;
        this.sites = sites;
        this.charts = charts;
        this.lists = lists;
        this.linker = linker;
        this.taskRunner = taskRunner;
        this.tx = tx;
    }

    /**
     * Next release: the coming Friday 8:00 Central (today, if it is Friday before 8:00). Chart date as the
     * scraper sets it: weekly = release day, monthly = first day of the month before, otherwise the release day.
     */
    public static Defaults defaults(String periodicity, ZonedDateTime now) {
        ZonedDateTime local = now.withZoneSameInstant(DEFAULT_ZONE);
        LocalDate release = local.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        if (release.equals(local.toLocalDate()) && !local.toLocalTime().isBefore(DEFAULT_TIME)) {
            release = release.plusWeeks(1);
        }
        LocalDate chartDate = "MONTHLY".equals(periodicity)
                ? release.minusMonths(1).withDayOfMonth(1)
                : release;
        return new Defaults(chartDate, release, DEFAULT_TIME, DEFAULT_ZONE);
    }

    /**
     * Spreadsheet, CSV or JSON ({@link ChartInputJson#FORMAT}). A JSON file names its chart (must be the form's
     * chart, if the form has one), may bring its chart date, release, title and an {@code import} block (mode,
     * createChart) – all of which take precedence over the form.
     */
    public ImportResult importList(ImportRequest form, String filename, byte[] content) {
        if (content == null || content.length == 0) {
            throw new ImportException("The file is empty.");
        }
        Chart formChart = form.chartId() == null ? null : charts.findById(form.chartId())
                .orElseThrow(() -> new ImportException("Unknown chart " + form.chartId() + "."));

        List<ParsedEntry> entries;
        Chart chart = formChart;
        ChartInfo toCreate = null;
        LocalDate chartDate = form.chartDate();
        OffsetDateTime releaseAt = form.releaseAt();
        Mode mode = form.mode() == null ? Mode.NEW : form.mode();
        String title = null;
        boolean fromFile = false;
        List<String> warnings = new ArrayList<>();

        if (ChartInputJson.looksLikeJson(content)) {
            ChartInput input = ChartInputJson.read(json, content);
            ChartInfo info = input.chart();
            if (formChart != null && !info.code().equals(formChart.code())) {
                throw new ImportException("The file is for chart " + info.code() + ", not for " + formChart.code() + ".");
            }
            if (chart == null) {
                chart = charts.findByCode(info.code()).orElse(null);
            }
            if (chart == null) {
                boolean create = input.instruction().createChart() != null
                        ? input.instruction().createChart() : form.createChart();
                if (!create) {
                    throw new ImportException("Chart " + info.code() + " is unknown. Tick \"create the chart\" (or put "
                            + "\"createChart\": true in the file's \"import\" block) to create it from the file.");
                }
                List<String> missing = new ArrayList<>();
                if (info.name() == null) missing.add("chart.name");
                if (info.periodicity() == null) missing.add("chart.periodicity");
                if (info.sourceName() == null) missing.add("chart.source.name");
                if (info.sourceUrl() == null) missing.add("chart.source.url");
                if (!missing.isEmpty()) {
                    throw new ImportException("To create chart " + info.code() + ", the file needs "
                            + String.join(", ", missing) + ".");
                }
                toCreate = info;
            } else {
                if (info.periodicity() != null && !info.periodicity().equals(chart.periodicity())) {
                    throw new ImportException("The file says chart " + chart.code() + " is " + info.periodicity()
                            + ", but it is " + chart.periodicity() + " – wrong file?");
                }
                if (info.name() != null && !info.name().equals(chart.name())) {
                    warnings.add("The file calls the chart \"" + info.name() + "\"; kept \"" + chart.name() + "\".");
                }
            }
            Edition edition = input.edition();
            if (edition.chartDate() != null) {
                chartDate = edition.chartDate();
                fromFile = true;
            }
            if (edition.releaseAt() != null) {
                releaseAt = edition.releaseAt();
                fromFile = true;
            }
            title = edition.title();
            if (input.instruction().mode() != null) {
                mode = input.instruction().mode();
            }
            entries = input.entries();
        } else {
            if (formChart == null) {
                throw new ImportException("Spreadsheets and CSV files need a chart – import them from the chart's "
                        + "import page. Only JSON files bring their own chart.");
            }
            entries = ListFileReader.read(filename, content);
        }
        if (chartDate == null) {
            throw new ImportException(formChart == null
                    ? "The file has no \"edition.chartDate\"." : "Please enter the chart date.");
        }

        String code = toCreate != null ? toCreate.code() : chart.code();
        String name = toCreate != null ? toCreate.name() : chart.name();
        String periodicity = toCreate != null ? toCreate.periodicity() : chart.periodicity();
        String listTitle = title != null ? title : "ONE_OFF".equals(periodicity) ? name
                : name + " – " + ScrapeService.periodLabel(periodicity, chartDate);
        LocalDate date = chartDate;
        OffsetDateTime release = releaseAt;
        Mode how = mode;
        Chart existingChart = chart;
        ChartInfo create = toCreate;

        record Stored(long listId, Outcome outcome) {
        }
        Stored stored = tx.execute(status -> {
            long chartId = existingChart != null ? existingChart.id()
                    : charts.createImportChart(create.code(), create.name(), create.sourceUrl(), create.periodicity(),
                    sites.findOrCreate(create.sourceName(), create.sourceUrl()), create.genres());
            Optional<Long> existing = lists.findIdByChartAndDate(chartId, date);
            if (existing.isPresent()) {
                if (how == Mode.NEW) {
                    throw new ImportException("There is already a list of " + name + " for " + date
                            + ". Choose \"replace\" to overwrite it.");
                }
                if (how == Mode.AUTO && sameList(existing.get(), listTitle, release, entries)) {
                    return new Stored(existing.get(), Outcome.UNCHANGED);
                }
                lists.delete(existing.get());
            }
            long listId = lists.insertImportedList(chartId, listTitle, date, release);
            lists.insertEntries(listId, entries);
            linker.linkUnlinkedEntries();
            return new Stored(listId, existing.isPresent() ? Outcome.REPLACED : Outcome.CREATED);
        });
        log.info("{}: list '{}' with {} entries from {}: {} (id={}, release {}{})", code, listTitle, entries.size(),
                filename, stored.outcome(), stored.listId(), release == null ? "now" : release,
                toCreate != null ? ", chart created" : "");

        String followUp = stored.outcome() == Outcome.UNCHANGED ? ""
                : taskRunner.afterNewList(stored.listId()).trim();
        return new ImportResult(stored.listId(), code, listTitle, entries.size(), stored.outcome(), followUp,
                date, release, fromFile, toCreate != null, List.copyOf(warnings));
    }

    /** Same title, release and entries (core fields and extras) as the stored list. */
    private boolean sameList(long listId, String title, OffsetDateTime releaseAt, List<ParsedEntry> entries) {
        boolean sameTitle = lists.findById(listId).map(l -> l.title().equals(title)).orElse(false);
        OffsetDateTime stored = lists.releaseAt(listId).orElse(null);
        boolean sameRelease = stored == null ? releaseAt == null
                : releaseAt != null && stored.toInstant().equals(releaseAt.toInstant());
        List<List<Object>> before = lists.findEntries(listId).stream()
                .map(e -> List.<Object>of(String.valueOf(e.currentRank()), e.tie(), String.valueOf(e.previousPeriodRank()),
                        e.artist(), e.songTitle(), String.valueOf(e.label()), String.valueOf(e.songwriters()),
                        String.valueOf(e.periodSpins()), new java.util.TreeMap<>(e.extra()).toString()))
                .toList();
        List<List<Object>> after = entries.stream()
                .map(e -> List.<Object>of(String.valueOf(e.currentRank()), e.tie(), String.valueOf(e.previousPeriodRank()),
                        e.artist(), e.songTitle(), String.valueOf(e.label()), String.valueOf(e.songwriters()),
                        String.valueOf(e.periodSpins()), new java.util.TreeMap<>(e.extra()).toString()))
                .toList();
        return sameTitle && sameRelease && before.equals(after);
    }
}
