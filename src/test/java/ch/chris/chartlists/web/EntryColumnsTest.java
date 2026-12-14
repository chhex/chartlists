package ch.chris.chartlists.web;

import ch.chris.chartlists.list.ChartEntry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EntryColumnsTest {

    private static ChartEntry entry(String previous, Integer spins, Map<String, Object> extra) {
        return new ChartEntry(1, 1, 1, false, previous, "A", "T", null, null, spins, extra, null, null);
    }

    private static List<String> headers(List<EntryColumns.Column> cols) {
        return cols.stream().map(EntryColumns.Column::header).toList();
    }

    @Test
    void bluegrassTodayWeeklyLooksLikeBefore() {
        EntryColumns c = EntryColumns.of(List.of(
                entry("8", 174, Map.of("spinsTotal", 442, "twoWeeksAgoRank", "15", "spins2w", 108, "spinsLw", 160))),
                "WEEKLY");

        assertThat(c.currentHeader()).isEqualTo("TW");
        assertThat(c.previousHeader()).isEqualTo("LW");
        assertThat(c.showPrevious()).isTrue();
        assertThat(c.showSpins()).isTrue();
        assertThat(headers(c.rankExtras())).containsExactly("2W");
        assertThat(headers(c.spinExtras())).containsExactly("LW", "2W", "Total");   // feste Reihenfolge
    }

    @Test
    void emptyColumnsAreHiddenAndUnknownExtrasAppended() {
        EntryColumns c = EntryColumns.of(List.of(
                entry("3", null, Map.of("someNewField", "x")),
                entry(null, null, Map.of())), "WEEKLY");

        assertThat(c.showSpins()).isFalse();
        assertThat(c.rankExtras()).isEmpty();
        assertThat(headers(c.spinExtras())).containsExactly("someNewField");
    }

    @Test
    void rootsMusicReportColumns() {
        EntryColumns c = EntryColumns.of(List.of(
                entry("18", null, Map.of("trend", "▲", "subGenre", "Traditional Bluegrass",
                        "searchArtist", "Bronwyn Keith Hynes"))), "WEEKLY");

        assertThat(c.showPrevious()).isTrue();
        assertThat(c.showSpins()).isFalse();
        assertThat(headers(c.rankExtras())).containsExactly("");                    // Trend, ohne Titel
        assertThat(headers(c.spinExtras())).containsExactly("Sub-Genre", "Searched as");
    }

    @Test
    void monthlyHeaders() {
        EntryColumns c = EntryColumns.of(List.of(entry("4", 650, Map.of())), "MONTHLY");

        assertThat(c.currentHeader()).isEqualTo("TM");
        assertThat(c.previousHeader()).isEqualTo("LM");
    }
}
