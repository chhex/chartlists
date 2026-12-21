package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ChartRepository;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.chart.ScrapeService;
import ch.chris.chartlists.importer.ChartInputJson.ChartInput;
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

    /**
     * @param chartDate    the date used (from a JSON file, if it says so; otherwise from the form)
     * @param releaseAt    the release used, null = right away
     * @param fromFile     date/release were taken from the file instead of the form
     */
    public record ImportResult(long listId, String title, int entries, boolean replaced, String followUp,
                               LocalDate chartDate, OffsetDateTime releaseAt, boolean fromFile) {
    }

    /** Suggested values for the form. */
    public record Defaults(LocalDate chartDate, LocalDate releaseDate, LocalTime releaseTime, ZoneId zone) {
    }

    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final SearchBasisLinker linker;
    private final TaskRunner taskRunner;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public ListImportService(ChartRepository charts, ChartListRepository lists, SearchBasisLinker linker,
                             TaskRunner taskRunner, TransactionTemplate tx, ObjectMapper json) {
        this.json = json;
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
     * Spreadsheet, CSV or JSON ({@link ChartInputJson#FORMAT}). A JSON file may name its chart (must be this one),
     * its chart date and its release; those take precedence over the form.
     *
     * @param releaseAt null = released right away
     * @param replace   an existing list of the same chart and date is replaced (e.g. a corrected spreadsheet)
     */
    public ImportResult importList(long chartId, LocalDate formChartDate, OffsetDateTime formReleaseAt,
                                   String filename, byte[] content, boolean replace) {
        Chart chart = charts.findById(chartId)
                .orElseThrow(() -> new ImportException("Unknown chart " + chartId + "."));
        if (content == null || content.length == 0) {
            throw new ImportException("The file is empty.");
        }
        List<ParsedEntry> entries;
        LocalDate chartDate = formChartDate;
        OffsetDateTime releaseAt = formReleaseAt;
        boolean fromFile = false;
        if (ChartInputJson.looksLikeJson(content)) {
            ChartInput input = ChartInputJson.read(json, content);
            if (input.chart() != null && !input.chart().equals(chart.code())) {
                throw new ImportException("The file is for chart " + input.chart() + ", not for " + chart.code() + ".");
            }
            if (input.chartDate() != null) {
                chartDate = input.chartDate();
                fromFile = true;
            }
            if (input.releaseAt() != null) {
                releaseAt = input.releaseAt();
                fromFile = true;
            }
            entries = input.entries();
        } else {
            entries = ListFileReader.read(filename, content);
        }
        if (chartDate == null) {
            throw new ImportException("Please enter the chart date.");
        }
        LocalDate date = chartDate;
        OffsetDateTime release = releaseAt;
        String title = "ONE_OFF".equals(chart.periodicity()) ? chart.name()
                : chart.name() + " – " + ScrapeService.periodLabel(chart.periodicity(), chartDate);

        record Stored(long listId, boolean replaced) {
        }
        Stored stored = tx.execute(status -> {
            Optional<Long> existing = lists.findIdByChartAndDate(chartId, date);
            if (existing.isPresent() && !replace) {
                throw new ImportException("There is already a list of " + chart.name() + " for " + date
                        + ". Tick \"replace\" to overwrite it.");
            }
            existing.ifPresent(lists::delete);
            long listId = lists.insertImportedList(chartId, title, date, release);
            lists.insertEntries(listId, entries);
            linker.linkUnlinkedEntries();
            return new Stored(listId, existing.isPresent());
        });
        log.info("{}: list '{}' with {} entries imported from {} (id={}, release {})", chart.code(), title,
                entries.size(), filename, stored.listId(), releaseAt == null ? "now" : releaseAt);

        String followUp = taskRunner.afterNewList(stored.listId());
        return new ImportResult(stored.listId(), title, entries.size(), stored.replaced(), followUp.trim(),
                chartDate, releaseAt, fromFile);
    }
}
