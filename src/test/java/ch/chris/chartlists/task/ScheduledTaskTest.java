package ch.chris.chartlists.task;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Reiner Unit-Test der Anzeige-Hilfen. */
class ScheduledTaskTest {

    private static ScheduledTask task(String cron, OffsetDateTime started, OffsetDateTime finished, String outcome) {
        return new ScheduledTask(1, "SCRAPE_WEEKLY", "Scrape Weekly", "SCRAPE", "BGT_WEEKLY",
                "Bluegrass Today Weekly", cron, true, started, finished, outcome, null, null);
    }

    @Test
    void describesDailyCronReadably() {
        assertThat(task("0 15 9 * * *", null, null, null).cronDescription()).isEqualTo("täglich 09:15");
        assertThat(task("0 0 18 * * *", null, null, null).cronDescription()).isEqualTo("täglich 18:00");
    }

    @Test
    void showsOtherCronsAsIs() {
        assertThat(task("0 15 9 * * FRI", null, null, null).cronDescription()).isEqualTo("0 15 9 * * FRI");
    }

    @Test
    void outcomeLabels() {
        OffsetDateTime now = OffsetDateTime.now();
        assertThat(task("0 15 9 * * *", null, null, null).lastOutcomeLabel()).isEqualTo("noch nie gelaufen");
        assertThat(task("0 15 9 * * *", now, null, null).lastOutcomeLabel()).isEqualTo("läuft …");
        assertThat(task("0 15 9 * * *", now, now, "ALREADY_EXISTS").lastOutcomeLabel()).isEqualTo("bereits vorhanden");
        assertThat(task("0 15 9 * * *", now, now, "FAILED").lastOutcomeCss()).isEqualTo("err");
    }

}
