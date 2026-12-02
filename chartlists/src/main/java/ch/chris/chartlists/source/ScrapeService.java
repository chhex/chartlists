package ch.chris.chartlists.source;

import ch.chris.chartlists.list.ChartListRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
 * Ein Scrape-Lauf: Quelle laden → parsen → plausibilisieren → als Liste speichern.
 * Existiert fuer Quelle + Chart-Datum schon eine Liste, wird nichts gespeichert.
 */
@Service
public class ScrapeService {

    private static final Logger log = LoggerFactory.getLogger(ScrapeService.class);
    private static final DateTimeFormatter TITLE_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    public enum Outcome { CREATED, ALREADY_EXISTS }

    public record ScrapeResult(Outcome outcome, long listId, LocalDate chartDate, int entryCount) {
    }

    private final SourceRepository sources;
    private final ChartListRepository lists;
    private final HtmlFetcher fetcher;
    private final Map<String, ChartParser> parsers;
    private final int minEntries;

    public ScrapeService(SourceRepository sources,
                         ChartListRepository lists,
                         HtmlFetcher fetcher,
                         List<ChartParser> parsers,
                         @Value("${app.scrape.min-entries:20}") int minEntries) {
        this.sources = sources;
        this.lists = lists;
        this.fetcher = fetcher;
        this.parsers = parsers.stream().collect(Collectors.toMap(ChartParser::type, Function.identity()));
        this.minEntries = minEntries;
    }

    @Transactional
    public ScrapeResult scrape(String sourceCode) {
        Source source = sources.findByCode(sourceCode)
                .orElseThrow(() -> new IllegalArgumentException("Unbekannte Quelle: " + sourceCode));
        ChartParser parser = Optional.ofNullable(parsers.get(source.parser()))
                .orElseThrow(() -> new IllegalStateException("Kein Parser fuer Typ " + source.parser()));

        String html = fetcher.fetch(source.url());
        ParsedChart chart = parser.parse(html);

        int count = chart.entries().size();
        if (count < minEntries) {
            throw new ChartParseException("Nur " + count + " Eintraege gefunden (erwartet mind. "
                    + minEntries + ") - Layout geaendert? Nichts gespeichert.");
        }

        Optional<Long> existing = lists.findIdBySourceAndDate(source.id(), chart.chartDate());
        if (existing.isPresent()) {
            log.info("{}: Liste vom {} existiert bereits (id={})", source.code(), chart.chartDate(), existing.get());
            return new ScrapeResult(Outcome.ALREADY_EXISTS, existing.get(), chart.chartDate(), count);
        }

        String title = source.name() + " – " + TITLE_DATE.format(chart.chartDate());
        long listId = lists.insertScrapedList(source.id(), title, chart.chartDate(), html);
        lists.insertEntries(listId, chart.entries());
        log.info("{}: Liste '{}' mit {} Eintraegen gespeichert (id={})", source.code(), title, count, listId);
        return new ScrapeResult(Outcome.CREATED, listId, chart.chartDate(), count);
    }

}
