package ch.chris.chartlists.chart;

import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.SearchBasisLinker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Ein Scrape-Lauf: Chart-Seite laden → parsen → plausibilisieren → als ChartList speichern.
 * Existiert fuer Chart + Chart-Datum schon eine Liste, wird nichts gespeichert.
 */
@Service
public class ScrapeService {

    private static final Logger log = LoggerFactory.getLogger(ScrapeService.class);
    private static final DateTimeFormatter TITLE_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TITLE_MONTH =
            DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH);

    public enum Outcome { CREATED, ALREADY_EXISTS }

    public record ScrapeResult(Outcome outcome, long listId, LocalDate chartDate, int entryCount) {
    }

    private final ChartRepository charts;
    private final ChartListRepository lists;
    private final HtmlFetcher fetcher;
    private final Map<String, ChartParser> parsers;
    private final SearchBasisLinker linker;

    public ScrapeService(ChartRepository charts,
                         ChartListRepository lists,
                         HtmlFetcher fetcher,
                         List<ChartParser> parsers,
                         SearchBasisLinker linker) {
        this.charts = charts;
        this.lists = lists;
        this.fetcher = fetcher;
        this.parsers = parsers.stream().collect(Collectors.toMap(ChartParser::type, Function.identity()));
        this.linker = linker;
    }

    @Transactional
    public ScrapeResult scrape(String chartCode) {
        Chart chart = charts.findByCode(chartCode)
                .orElseThrow(() -> new IllegalArgumentException("Unbekannter Chart: " + chartCode));
        ChartParser parser = Optional.ofNullable(parsers.get(chart.parser()))
                .orElseThrow(() -> new IllegalStateException("Kein Parser fuer Typ " + chart.parser()));

        String html = fetcher.fetch(chart.url());
        ParsedChart parsed = parser.parse(html);

        int count = parsed.entries().size();
        if (count < chart.minEntries()) {
            throw new ChartParseException("Nur " + count + " Eintraege gefunden (erwartet mind. "
                    + chart.minEntries() + ") - Layout geaendert? Nichts gespeichert.");
        }

        Optional<Long> existing = lists.findIdByChartAndDate(chart.id(), parsed.chartDate());
        if (existing.isPresent()) {
            log.info("{}: Liste vom {} existiert bereits (id={})", chart.code(), parsed.chartDate(), existing.get());
            return new ScrapeResult(Outcome.ALREADY_EXISTS, existing.get(), parsed.chartDate(), count);
        }

        DateTimeFormatter titleFormat = "MONTHLY".equals(chart.periodicity()) ? TITLE_MONTH : TITLE_DATE;
        String title = chart.name() + " – " + titleFormat.format(parsed.chartDate());
        long listId = lists.insertScrapedList(chart.id(), title, parsed.chartDate(), html);
        lists.insertEntries(listId, parsed.entries());
        linker.linkUnlinkedEntries();
        log.info("{}: Liste '{}' mit {} Eintraegen gespeichert (id={})", chart.code(), title, count, listId);
        return new ScrapeResult(Outcome.CREATED, listId, parsed.chartDate(), count);
    }

}
