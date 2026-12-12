package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Monthly layout of the Bluegrass Today page: 4 columns, date = month of the airplay. */
class BluegrassTodayMonthlyParserTest {

    private static ParsedChart chart;

    @BeforeAll
    static void parse() {
        chart = new BluegrassTodayChartParser().parse(Fixtures.load(Fixtures.BGT_MONTHLY));
    }

    private static List<ParsedEntry> entries() {
        return chart.entries();
    }

    @Test
    void dateIsFirstOfPreviousMonth() {
        assertThat(chart.chartDate()).isEqualTo(LocalDate.of(2026, 11, 1));   // "Posted December 1, 2026"
    }

    @Test
    void readsAllRows() {
        assertThat(entries()).hasSize(31);
        assertThat(entries().get(30).songTitle()).isEqualTo("Bottom Of A Glass");
        assertThat(entries().get(30).currentRank()).isEqualTo(30);
    }

    @Test
    void firstEntryCompletely() {
        ParsedEntry e = entries().get(0);
        assertThat(e.currentRank()).isEqualTo(1);
        assertThat(e.tie()).isFalse();
        assertThat(e.previousPeriodRank()).isEqualTo("4");
        assertThat(e.artist()).isEqualTo("Jaelee Roberts");
        assertThat(e.songTitle()).isEqualTo("White Liar");
        assertThat(e.label()).isEqualTo("Mountain Home Music Company");
        assertThat(e.songwriters()).isEqualTo("Miranda Lambert, Natalie Hemby");
        assertThat(e.periodSpins()).isEqualTo(650);
        assertThat(e.extra()).isEmpty();
    }

    @Test
    void markersTiesAndEntities() {
        assertThat(entries().get(4).previousPeriodRank()).isEqualTo("*30");
        assertThat(entries().get(5).previousPeriodRank()).isEqualTo("D");
        assertThat(entries().get(9).previousPeriodRank()).isEqualTo("R");

        ParsedEntry tie1 = entries().get(21);
        ParsedEntry tie2 = entries().get(22);
        assertThat(tie1.currentRank()).isEqualTo(22);
        assertThat(tie1.tie()).isTrue();
        assertThat(tie2.currentRank()).isEqualTo(22);
        assertThat(tie2.artist()).isEqualTo("Dailey & Vincent");
        assertThat(tie2.songTitle()).isEqualTo("I'll Keep Going");
        assertThat(entries().get(23).currentRank()).isEqualTo(23);

        assertThat(entries().get(8).artist()).isEqualTo("Rosine (feat. Alison Brown & Mark O'Connor)");
        assertThat(entries().get(13).label()).isEqualTo("Billy Strings / Reprise");
    }
}
