package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reiner Unit-Test (kein Docker): Parser gegen die gekuerzte Fixture. */
class BluegrassTodayChartParserTest {

    private static ParsedChart chart;

    @BeforeAll
    static void parse() {
        chart = new BluegrassTodayChartParser().parse(Fixtures.load(Fixtures.BGT_WEEKLY));
    }

    @Test
    void readsChartDate() {
        assertThat(chart.chartDate()).isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void readsAllRowsInOrder() {
        List<ParsedEntry> e = chart.entries();
        assertThat(e).hasSize(7);
        assertThat(e).extracting(ParsedEntry::position).containsExactly(1, 2, 3, 4, 5, 6, 7);
    }

    @Test
    void readsFirstEntryCompletely() {
        ParsedEntry first = chart.entries().get(0);
        assertThat(first.currentRank()).isEqualTo(1);
        assertThat(first.tie()).isFalse();
        assertThat(first.previousPeriodRank()).isEqualTo("8");
        assertThat(first.extra().get("twoWeeksAgoRank")).isEqualTo("15");
        assertThat(first.artist()).isEqualTo("Authentic Unlimited");
        assertThat(first.songTitle()).isEqualTo("City Of Angels");
        assertThat(first.label()).isEqualTo("Edisonic");
        assertThat(first.songwriters()).isEqualTo("John Colton Baker");
        assertThat(first.periodSpins()).isEqualTo(174);
        assertThat(first.extra().get("spinsLw")).isEqualTo(160);
        assertThat(first.extra().get("spins2w")).isEqualTo(108);
        assertThat(first.extra().get("spinsTotal")).isEqualTo(442);
    }

    @Test
    void keepsRawMarkersInPreviousRanks() {
        ParsedEntry second = chart.entries().get(1);   // 2W "*29"
        assertThat(second.extra().get("twoWeeksAgoRank")).isEqualTo("*29");

        ParsedEntry grascals = chart.entries().get(3); // 2W leer, LW "R"
        assertThat(grascals.extra()).doesNotContainKey("twoWeeksAgoRank");
        assertThat(grascals.previousPeriodRank()).isEqualTo("R");
    }

    @Test
    void handlesEmptySpinsAndTitleMarkers() {
        ParsedEntry timberline = chart.entries().get(4); // Debut: nur Spins TW
        assertThat(timberline.artist()).isEqualTo("Timberline Road");
        assertThat(timberline.songTitle()).isEqualTo("Pearl Hart [BG]");
        assertThat(timberline.previousPeriodRank()).isEqualTo("D");
        assertThat(timberline.periodSpins()).isEqualTo(111);
        assertThat(timberline.extra()).doesNotContainKey("spinsLw");
        assertThat(timberline.extra()).doesNotContainKey("spins2w");
    }

    @Test
    void detectsTiesAndDecodesEntities() {
        ParsedEntry a = chart.entries().get(5);
        ParsedEntry b = chart.entries().get(6);
        assertThat(a.currentRank()).isEqualTo(26);
        assertThat(b.currentRank()).isEqualTo(26);
        assertThat(a.tie()).isTrue();
        assertThat(b.tie()).isTrue();
        assertThat(b.artist()).isEqualTo("Travelin' McCoury's");
        assertThat(chart.entries().get(3).songTitle()).isEqualTo("Memories I Ain't Missing");
    }

    @Test
    void failsLoudlyOnUnknownLayout() {
        assertThatThrownBy(() -> new BluegrassTodayChartParser().parse("<html><body>nix</body></html>"))
                .isInstanceOf(ChartParseException.class)
                .hasMessageContaining("Chart-Tabelle");
    }

}
