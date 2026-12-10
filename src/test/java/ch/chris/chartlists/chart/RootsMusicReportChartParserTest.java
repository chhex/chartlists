package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RootsMusicReportChartParserTest {

    private final RootsMusicReportChartParser parser = new RootsMusicReportChartParser();

    private ParsedChart chart() {
        return parser.parse(Fixtures.load(Fixtures.RMR_BLUEGRASS));
    }

    @Test
    void dateAndEntries() {
        ParsedChart c = chart();
        assertThat(c.chartDate()).isEqualTo(LocalDate.of(2026, 11, 28));
        assertThat(c.entries()).hasSize(9);
        assertThat(c.entries()).extracting(ParsedEntry::position).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9);
        assertThat(c.entries()).extracting(ParsedEntry::currentRank).containsExactly(1, 5, 6, 17, 18, 19, 21, 28, 42);
    }

    @Test
    void firstRowWithShortenedArtist() {
        ParsedEntry e = chart().entries().get(0);
        assertThat(e.artist()).isEqualTo("Bronwyn");
        assertThat(e.songTitle()).isEqualTo("Johnny Ray");
        assertThat(e.previousPeriodRank()).isEqualTo("18");
        assertThat(e.tie()).isFalse();
        assertThat(e.label()).isNull();
        assertThat(e.periodSpins()).isNull();
        assertThat(e.extra()).containsEntry("trend", "▲")
                .containsEntry("subGenre", "Traditional Bluegrass")
                .containsEntry("searchArtist", "Bronwyn Keith Hynes");
    }

    @Test
    void specialCases() {
        List<ParsedEntry> e = chart().entries();
        assertThat(e.get(1).extra()).containsEntry("trend", "▼");
        assertThat(e.get(2).previousPeriodRank()).as("LW '-'").isNull();
        assertThat(e.get(3).songTitle()).isEqualTo("Whiskey Drinking Man (Live)");
        assertThat(e.get(4).extra()).containsEntry("trend", "NEW");
        // Slug kuerzer als der angezeigte Name -> kein Suchname
        assertThat(e.get(5).artist()).isEqualTo("Daniel Grindstaff & The Uptown Troubadours");
        assertThat(e.get(5).extra()).doesNotContainKey("searchArtist");
        assertThat(e.get(6).songTitle()).isEqualTo("I’m Putting You out of My Misery");
        assertThat(e.get(7).extra()).containsEntry("trend", "=");
        assertThat(e.get(7).previousPeriodRank()).isEqualTo("28");
        assertThat(e.get(8).songTitle()).isEqualTo("E Tune (feat. Béla Fleck)");
    }

    @Test
    void subGenreChartWithoutSubGenreColumn() {
        ParsedChart c = parser.parse(Fixtures.load(Fixtures.RMR_ACOUSTIC_BLUES));

        assertThat(c.chartDate()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(c.entries()).extracting(ParsedEntry::currentRank).containsExactly(1, 2, 5, 8, 13);
        ParsedEntry first = c.entries().get(0);
        assertThat(first.artist()).isEqualTo("Christopher Wyze & The Tellers");
        assertThat(first.songTitle()).isEqualTo("Naptown Blues");
        assertThat(first.extra()).containsEntry("trend", "▲").doesNotContainKey("subGenre");
        assertThat(c.entries().get(1).extra()).containsEntry("trend", "=");
        assertThat(c.entries().get(3).previousPeriodRank()).isNull();
        assertThat(c.entries().get(4).songTitle()).isEqualTo("They Don’t Make ‘Em Like They Used to (feat. Take 6)");
    }

    @Test
    void fullNameFromSlug() {
        assertThat(RootsMusicReportChartParser.fullNameFromSlug("Bronwyn", "/bands/view/94543/bronwyn-keith-hynes"))
                .isEqualTo("Bronwyn Keith Hynes");
        assertThat(RootsMusicReportChartParser.fullNameFromSlug("Sister Sadie", "/bands/view/29481/sister-sadie"))
                .as("gleich lang").isNull();
        assertThat(RootsMusicReportChartParser.fullNameFromSlug("Wilson Banjo Co.", "/bands/view/23928/wilson-banjo-co"))
                .isNull();
        assertThat(RootsMusicReportChartParser.fullNameFromSlug("Jim", "/bands/view/1/john-smith")).as("anderer Name").isNull();
        assertThat(RootsMusicReportChartParser.fullNameFromSlug("Bronwyn", "/somewhere/else")).isNull();
    }

    @Test
    void trend() {
        assertThat(RootsMusicReportChartParser.trend("▲")).isEqualTo("▲");
        assertThat(RootsMusicReportChartParser.trend("*NEW*")).isEqualTo("NEW");
        assertThat(RootsMusicReportChartParser.trend("-")).isEqualTo("=");
        assertThat(RootsMusicReportChartParser.trend("")).isNull();
    }

    @Test
    void otherPageFailsClearly() {
        assertThatThrownBy(() -> parser.parse("<html><body><h2 id='page_title'>for the Week of Nov 28, 2026</h2>"
                + "<table><tr><td>x</td></tr></table></body></html>"))
                .isInstanceOf(ChartParseException.class)
                .hasMessageContaining("Chart-Tabelle");
    }
}
