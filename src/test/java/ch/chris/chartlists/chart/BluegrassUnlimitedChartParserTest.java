package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BluegrassUnlimitedChartParserTest {

    private final BluegrassUnlimitedChartParser parser = new BluegrassUnlimitedChartParser();

    private List<ParsedEntry> entries() {
        return parser.parse(Fixtures.load(Fixtures.BU_TOP30)).entries();
    }

    @Test
    void monthAndOnlyFirstList() {
        ParsedChart c = parser.parse(Fixtures.load(Fixtures.BU_TOP30));

        assertThat(c.chartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(c.entries()).hasSize(9);                                   // Vormonat-Liste ignoriert
        assertThat(c.entries()).extracting(ParsedEntry::songTitle).doesNotContain("Finding your Way Home");
    }

    @Test
    void firstEntryLongFormat() {
        ParsedEntry e = entries().get(0);
        assertThat(e.songTitle()).isEqualTo("A Brand New Whipporwill");
        assertThat(e.artist()).isEqualTo("Junior Sisk");
        assertThat(e.currentRank()).isEqualTo(1);
        assertThat(e.previousPeriodRank()).isEqualTo("3");
        assertThat(e.extra()).containsEntry("monthsOnChart", 6);
    }

    @Test
    void normalEntries() {
        List<ParsedEntry> e = entries();
        assertThat(e.get(1).songTitle()).isEqualTo("Square Dance Friday Night");
        assertThat(e.get(1).artist()).isEqualTo("Lonesome River Band");
        assertThat(e.get(1).previousPeriodRank()).isEqualTo("4");
        assertThat(e.get(1).extra()).containsEntry("monthsOnChart", 13);
        assertThat(e.get(2).artist()).isEqualTo("Dailey & Vincent");
    }

    @Test
    void previousMonthTieAndGuests() {
        List<ParsedEntry> e = entries();
        assertThat(e.get(3).songTitle()).isEqualTo("Tenth Day of September");
        assertThat(e.get(3).previousPeriodRank()).isEqualTo("*30");
        assertThat(e.get(4).artist()).isEqualTo("Old Crow Medicine Show feat. Del McCoury, Molly Tuttle");
    }

    @Test
    void dashMissingOrInsideTitle() {
        List<ParsedEntry> e = entries();
        assertThat(e.get(5).songTitle()).isEqualTo("Memories on the Moon");
        assertThat(e.get(5).artist()).isEqualTo("Jaylee Roberts");
        assertThat(e.get(5).previousPeriodRank()).as("neu").isNull();
        assertThat(e.get(5).extra()).containsEntry("monthsOnChart", 1);
        assertThat(e.get(6).songTitle()).isEqualTo("Bound to Ride");
        assertThat(e.get(6).artist()).isEqualTo("Dolly Parton & the First Ladies of Bluegrass");
    }

    @Test
    void tieThisMonthSharesRank() {
        List<ParsedEntry> e = entries();
        assertThat(e.get(6).tie()).isFalse();
        assertThat(e.get(7).songTitle()).isEqualTo("Red Ball Rocket Train");
        assertThat(e.get(7).artist()).isEqualTo("High Fidelity");
        assertThat(e.get(8).songTitle()).isEqualTo("Looking Past You");
        assertThat(e.get(7).tie()).isTrue();
        assertThat(e.get(8).tie()).isTrue();
        assertThat(e.get(7).currentRank()).isEqualTo(8);
        assertThat(e.get(8).currentRank()).isEqualTo(8);
        assertThat(e.get(8).position()).isEqualTo(9);
    }

    @Test
    void previousFormats() {
        assertThat(BluegrassUnlimitedChartParser.previous("#3 last month")).isEqualTo("3");
        assertThat(BluegrassUnlimitedChartParser.previous(" 24")).isEqualTo("24");
        assertThat(BluegrassUnlimitedChartParser.previous("T30")).isEqualTo("*30");
        assertThat(BluegrassUnlimitedChartParser.previous("-")).isNull();
    }

    @Test
    void otherPageFailsClearly() {
        assertThatThrownBy(() -> parser.parse("<html><body><p>Nothing here</p><ol><li>x</li></ol></body></html>"))
                .isInstanceOf(ChartParseException.class)
                .hasMessageContaining("Einleitung");
    }
}
