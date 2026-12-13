package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MonitorLatinoChartParserTest {

    private static ParsedChart chart;

    @BeforeAll
    static void parse() {
        chart = new MonitorLatinoChartParser().parse(Fixtures.load(Fixtures.ML_SALSA_RD));
    }

    private static List<ParsedEntry> entries() {
        return chart.entries();
    }

    @Test
    void dateIsEndOfPeriod() {
        assertThat(chart.chartDate()).isEqualTo(LocalDate.of(2026, 11, 30));   // "… al 30 de Noviembre de 2026"
        assertThat(MonitorLatinoChartParser.periodEnd("Del 1 de Enero al 31 de Diciembre de 2026"))
                .isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void readsAllEntriesInOrder() {
        assertThat(entries()).hasSize(106);
        ParsedEntry first = entries().get(0);
        assertThat(first.currentRank()).isEqualTo(1);
        assertThat(first.artist()).isEqualTo("Yiyo Sarante");
        assertThat(first.songTitle()).isEqualTo("Me Dio Pa Llamarte");
        assertThat(first.label()).isEqualTo("Independiente");
        assertThat(first.tie()).isFalse();
        assertThat(first.extra()).containsEntry("impressions", "48.65k").doesNotContainKey("searchArtist");
    }

    @Test
    void equalRanksAreTies() {
        List<ParsedEntry> at74 = entries().stream().filter(e -> e.currentRank() == 74).toList();
        assertThat(at74).hasSizeGreaterThan(1).allMatch(ParsedEntry::tie);
        assertThat(entries().get(5).tie()).isFalse();
    }

    @Test
    void featuredArtistIsSearchedAsMainArtist() {
        ParsedEntry e = entries().get(5);
        assertThat(e.artist()).isEqualTo("Wilbert Taveras ft Willito Otero");
        assertThat(e.extra()).containsEntry("searchArtist", "Wilbert Taveras");
    }

    @Test
    void strayUnderscoreIsRemoved() {
        assertThat(entries()).extracting(ParsedEntry::songTitle).contains("Rompecintura")
                .noneMatch(t -> t.endsWith("_"));
    }

    @Test
    void failsLoudlyOnUnknownLayout() {
        assertThatThrownBy(() -> new MonitorLatinoChartParser().parse("<html><body>nix</body></html>"))
                .isInstanceOf(ChartParseException.class)
                .hasMessageContaining("var result");
    }

    @Test
    void bachataHasNoTiesAndSameStructure() {
        ParsedChart bachata = new MonitorLatinoChartParser().parse(Fixtures.load(Fixtures.ML_BACHATA_RD));
        assertThat(bachata.chartDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(bachata.entries()).hasSize(100).noneMatch(ParsedEntry::tie);
        ParsedEntry second = bachata.entries().get(1);
        assertThat(second.artist()).isEqualTo("Romeo Santos ft Prince Royce");
        assertThat(second.songTitle()).isEqualTo("Lokita Por Mi");
        assertThat(second.extra()).containsEntry("searchArtist", "Romeo Santos");
    }
}
