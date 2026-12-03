package ch.chris.chartlists.task;

import ch.chris.chartlists.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Scheduler global an: aktive Tasks sind beim Start angemeldet,
 * Deaktivieren/Aktivieren meldet sofort ab bzw. an (ohne Neustart).
 * Cron 09:15 feuert waehrend des Tests nicht.
 */
@SpringBootTest(properties = "app.scheduler.enabled=true")
class TaskSchedulerIT extends AbstractIntegrationTest {

    @Autowired TaskSchedulerService scheduler;
    @Autowired TaskRepository tasks;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void restore() {
        scheduler.setEnabled("SCRAPE_WEEKLY", true);
    }

    @Test
    void enabledTasksAreRegisteredOnStartup() {
        assertThat(scheduler.isGloballyEnabled()).isTrue();
        assertThat(scheduler.isRegistered("SCRAPE_WEEKLY")).isTrue();
        assertThat(scheduler.isRegistered("SCRAPE_GRASSICANA")).isTrue();
        assertThat(scheduler.isRegistered("SCRAPE_GOSPEL")).isTrue();
    }

    @Test
    void disableUnregistersAndEnableRegistersAgain() {
        scheduler.setEnabled("SCRAPE_WEEKLY", false);
        assertThat(scheduler.isRegistered("SCRAPE_WEEKLY")).isFalse();
        assertThat(scheduler.nextRun(tasks.findByCode("SCRAPE_WEEKLY").orElseThrow())).isEmpty();

        scheduler.setEnabled("SCRAPE_WEEKLY", true);
        assertThat(scheduler.isRegistered("SCRAPE_WEEKLY")).isTrue();
        assertThat(scheduler.nextRun(tasks.findByCode("SCRAPE_WEEKLY").orElseThrow()))
                .hasValueSatisfying(next -> {
                    assertThat(next.getHour()).isEqualTo(9);
                    assertThat(next.getMinute()).isEqualTo(15);
                });
    }

}
