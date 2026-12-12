package ch.chris.chartlists.playlist;

import ch.chris.chartlists.playlist.PlaylistRepository.CurrentList;
import ch.chris.chartlists.playlist.PlaylistRepository.Target;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PlaylistTextTest {

    private static Target target(String url) {
        return new Target(1, 1, "BGT_WEEKLY", "Bluegrass Today Weekly", url, "WEEKLY", 1, null, true, true,
                null, null, null, null, null, null, null);
    }

    private static final CurrentList LIST =
            new CurrentList(7, "Bluegrass Today Weekly Airplay Chart", LocalDate.of(2026, 11, 27), 50);

    @Test
    void name() {
        assertThat(PlaylistWriter.name("Bluegrass Today Weekly", "WEEKLY", LIST))
                .isEqualTo("Bluegrass Today Weekly · 27.11.2026");
    }

    @Test
    void bluegrassUnlimitedName() {
        CurrentList november = new CurrentList(9, "Bluegrass Unlimited Top 30", LocalDate.of(2026, 11, 1), 31);
        assertThat(PlaylistWriter.name("Bluegrass Unlimited Top 30", "MONTHLY", november))
                .isEqualTo("Bluegrass Unlimited Top 30 · November 2026");
    }

    @Test
    void yearlyNameShowsYear() {
        CurrentList ytd = new CurrentList(11, "Monitor Latino Salsa RD", LocalDate.of(2026, 11, 30), 106);
        assertThat(PlaylistWriter.name("Monitor Latino Salsa RD", "YEARLY", ytd))
                .isEqualTo("Monitor Latino Salsa RD · 2026");
    }

    @Test
    void monthlyNameShowsMonth() {
        assertThat(PlaylistWriter.name("Bluegrass Today Monthly", "MONTHLY", LIST))
                .isEqualTo("Bluegrass Today Monthly · November 2026");
    }

    @Test
    void description() {
        assertThat(PlaylistWriter.description(target("https://www.bluegrasstoday.com/weekly-airplay-chart/"), LIST, 47))
                .isEqualTo("bluegrasstoday.com · Bluegrass Today Weekly Airplay Chart (bluegrasstoday.com/weekly-airplay-chart/)"
                        + " · inoffiziell, automatisch erstellt · 47 von 50 Songs");
    }

    @Test
    void tooLongDescriptionDropsUrlFirstThenTruncates() {
        String longUrl = "https://bluegrasstoday.com/" + "x".repeat(250);
        String d = PlaylistWriter.description(target(longUrl), LIST, 47);
        assertThat(d).doesNotContain("xxx").endsWith("47 von 50 Songs");

        CurrentList hugeTitle = new CurrentList(7, "T".repeat(400), LocalDate.of(2026, 11, 27), 50);
        assertThat(PlaylistWriter.description(target(longUrl), hugeTitle, 47)).hasSize(PlaylistWriter.MAX_DESCRIPTION);
    }

    @Test
    void missingTitleFallsBackToChartName() {
        CurrentList noTitle = new CurrentList(7, null, LocalDate.of(2026, 11, 27), 5);
        assertThat(PlaylistWriter.description(target("https://bluegrasstoday.com/gospel/"), noTitle, 5))
                .startsWith("bluegrasstoday.com · Bluegrass Today Weekly (");
    }
}
