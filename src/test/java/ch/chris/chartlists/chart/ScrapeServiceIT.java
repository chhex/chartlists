package ch.chris.chartlists.chart;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.list.ChartEntry;
import ch.chris.chartlists.chart.ScrapeService.Outcome;
import ch.chris.chartlists.chart.ScrapeService.ScrapeResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Scrape-Ablauf gegen echte Postgres; nur der HTTP-Abruf ist durch die Fixture ersetzt.
 * min_entries der Quelle auf 5 gesetzt, weil die Fixture gekuerzt ist (7 Zeilen).
 */
@SpringBootTest
class ScrapeServiceIT extends AbstractIntegrationTest {

    @MockitoBean
    HtmlFetcher fetcher;

    @Autowired
    ScrapeService scrapeService;

    @Autowired
    ChartListRepository lists;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM chart_list");
        jdbc.update("UPDATE CHART SET MIN_ENTRIES = 5 WHERE CODE IN ('BGT_WEEKLY', 'RMR_BLUEGRASS', 'BU_TOP30')");
    }

    @Test
    void savesListWithEntriesAndRawHtml() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));

        ScrapeResult result = scrapeService.scrape("BGT_WEEKLY");

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.chartDate()).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(result.entryCount()).isEqualTo(7);

        ChartList list = lists.findById(result.listId()).orElseThrow();
        assertThat(list.title()).isEqualTo("Bluegrass Today Weekly – 27.11.2026");
        assertThat(list.origin()).isEqualTo("SCRAPE");
        assertThat(list.entryCount()).isEqualTo(7);

        List<ChartEntry> entries = lists.findEntries(result.listId());
        assertThat(entries.get(0).artist()).isEqualTo("Authentic Unlimited");
        assertThat(entries.get(6).currentRankDisplay()).isEqualTo("*26");

        // Kernfelder typisiert, Bluegrass-Today-Spezifisches in EXTRA (JSONB) - Hin- und Rueckweg
        ChartEntry first = entries.get(0);
        assertThat(first.previousPeriodRank()).isEqualTo("8");
        assertThat(first.periodSpins()).isEqualTo(174);
        assertThat(first.extra()).containsEntry("twoWeeksAgoRank", "15")
                .containsEntry("spinsLw", 160).containsEntry("spins2w", 108).containsEntry("spinsTotal", 442);

        // jeder Eintrag ist mit seiner Suchbasis verknuepft (Schritt 5)
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM CHART_ENTRY WHERE CHART_LIST_ID = ? AND SEARCH_BASIS_ID IS NULL",
                Integer.class, result.listId())).isZero();

        Integer rawLength = jdbc.queryForObject(
                "SELECT length(raw_html) FROM chart_list WHERE id = ?", Integer.class, result.listId());
        assertThat(rawLength).isPositive();
    }

    @Test
    void rootsMusicReportWithShortenedArtist() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.RMR_BLUEGRASS));

        ScrapeResult result = scrapeService.scrape("RMR_BLUEGRASS");

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.chartDate()).isEqualTo(LocalDate.of(2026, 11, 28));
        assertThat(result.entryCount()).isEqualTo(9);

        ChartEntry first = lists.findEntries(result.listId()).get(0);
        assertThat(first.artist()).isEqualTo("Bronwyn");
        assertThat(first.extra()).containsEntry("subGenre", "Traditional Bluegrass").containsEntry("trend", "▲");

        // Schluessel aus dem angezeigten Namen, Suchbegriff aus dem volleren Namen der Quelle
        assertThat(jdbc.queryForMap("""
                SELECT B.KEY_ARTIST, B.SEARCH_ARTIST FROM SEARCH_BASIS B
                  JOIN CHART_ENTRY E ON E.SEARCH_BASIS_ID = B.ID WHERE E.ID = ?""", first.id()))
                .containsEntry("key_artist", "bronwyn")
                .containsEntry("search_artist", "Bronwyn Keith Hynes");
    }

    @Test
    void bluegrassUnlimitedMonthly() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BU_TOP30));

        ScrapeResult result = scrapeService.scrape("BU_TOP30");

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.chartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(result.entryCount()).isEqualTo(9);
        assertThat(lists.findEntries(result.listId()).get(8).currentRankDisplay()).isEqualTo("*8");
        assertThat(lists.findById(result.listId()).orElseThrow().title())
                .isEqualTo("Bluegrass Unlimited Top 30 – November 2026");

        // derselbe Monat am naechsten Tag: nichts Neues
        assertThat(scrapeService.scrape("BU_TOP30").outcome()).isNotEqualTo(Outcome.CREATED);
    }

    @Test
    void bluegrassTodayMonthly() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_MONTHLY));

        ScrapeResult result = scrapeService.scrape("BGT_MONTHLY");

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.chartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(result.entryCount()).isEqualTo(31);
        assertThat(lists.findById(result.listId()).orElseThrow().title())
                .isEqualTo("Bluegrass Today Monthly – November 2026");
    }

    @Test
    void monitorLatinoYearlyRunningTotal() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.ML_SALSA_RD));

        ScrapeResult result = scrapeService.scrape("ML_SALSA_RD_YEAR");

        assertThat(result.outcome()).isEqualTo(Outcome.CREATED);
        assertThat(result.chartDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(result.entryCount()).isEqualTo(106);
        assertThat(lists.findById(result.listId()).orElseThrow().title())
                .isEqualTo("Monitor Latino Salsa RD – 2026 (Stand 30.11.2026)");
        assertThat(lists.findEntries(result.listId()).get(5).extra()).containsEntry("searchArtist", "Wilbert Taveras");
    }

    @Test
    void secondRunForSameChartDateStoresNothing() {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));

        ScrapeResult first = scrapeService.scrape("BGT_WEEKLY");
        ScrapeResult second = scrapeService.scrape("BGT_WEEKLY");

        assertThat(second.outcome()).isEqualTo(Outcome.ALREADY_EXISTS);
        assertThat(second.listId()).isEqualTo(first.listId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chart_list", Integer.class)).isEqualTo(1);
    }

    @Test
    void tooFewEntriesFailsAndStoresNothing() {
        String oneRow = Fixtures.load(Fixtures.BGT_WEEKLY)
                .replaceAll("(?s)(<tbody>.*?</tr>).*(</tbody>)", "$1\n$2");
        when(fetcher.fetch(anyString())).thenReturn(oneRow);

        assertThatThrownBy(() -> scrapeService.scrape("BGT_WEEKLY"))
                .isInstanceOf(ChartParseException.class)
                .hasMessageContaining("Nur 1 Eintraege");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chart_list", Integer.class)).isZero();
    }

    @Test
    void unknownChartIsRejected() {
        assertThatThrownBy(() -> scrapeService.scrape("GIBTS_NICHT"))
                .isInstanceOf(IllegalArgumentException.class);
    }

}
