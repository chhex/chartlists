package ch.chris.chartlists;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Smoke-Test: voller Context gegen echte Postgres, Migrationen laufen,
 * Startseite zeigt Status ("DB ok", Flyway V6), die drei Charts mit Site und Genres und den Link zu den Tasks.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HomePageIT extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** "21 – playlist max rank" for V21__playlist_max_rank.sql – the newest migration, as shown on the page. */
    private static String latestMigration() throws java.io.IOException {
        var resources = new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                .getResources("classpath:db/migration/V*__*.sql");
        String newest = java.util.Arrays.stream(resources)
                .map(org.springframework.core.io.Resource::getFilename)
                .max(java.util.Comparator.comparingInt(f -> Integer.parseInt(f.substring(1, f.indexOf("__")))))
                .orElseThrow();
        String version = newest.substring(1, newest.indexOf("__"));
        String description = newest.substring(newest.indexOf("__") + 2, newest.length() - 4).replace('_', ' ');
        return version + " – " + description;
    }

    @Test
    void homePageShowsStatusAndCharts() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("DB ok")))
                .andExpect(content().string(containsString(latestMigration())))
                .andExpect(content().string(containsString("Bluegrass Today Weekly")))
                .andExpect(content().string(containsString("Bluegrass Today Grassicana")))
                .andExpect(content().string(containsString("Bluegrass Today Gospel")))
                .andExpect(content().string(containsString("Americana")))
                // Gliederung nach Anbieter: Abschnitt mit Link auf die Anbieter-Seite, Navigation dito
                .andExpect(content().string(containsString("href=\"https://bluegrasstoday.com\"")))
                .andExpect(content().string(containsString("href=\"/sites/")))
                .andExpect(content().string(containsString("Tasks page")));
    }

    @Test
    void oldListsPageRedirectsToOverview() throws Exception {
        mvc.perform(get("/lists"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void sitePageShowsChartsAndAllLists() throws Exception {
        Long siteId = jdbc.queryForObject("SELECT ID FROM SITE WHERE NAME = 'Bluegrass Today'", Long.class);
        mvc.perform(get("/sites/{id}", siteId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bluegrass Today Grassicana")))
                .andExpect(content().string(containsString("All lists")))
                .andExpect(content().string(containsString("class=\"active\"")));
    }

    @Test
    void rootsMusicReportIsSecondProviderWithPrivatePlaylists() throws Exception {
        mvc.perform(get("/"))
                .andExpect(content().string(containsString("Roots Music Report")))
                .andExpect(content().string(containsString("RMR Blues")))
                .andExpect(content().string(containsString("RMR Acoustic Blues")))
                .andExpect(content().string(containsString("RMR R&amp;B")))
                .andExpect(content().string(containsString("Bluegrass Today Monthly")))
                .andExpect(content().string(containsString("Monitor Latino Salsa RD")))
                .andExpect(content().string(containsString("Monitor Latino Bachata RD")))
                .andExpect(content().string(containsString("href=\"https://www.rootsmusicreport.com\"")));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM CHART_PLAYLIST P JOIN CHART C ON C.ID = P.CHART_ID
                 WHERE C.CODE LIKE 'RMR%' AND NOT P.IS_PUBLIC""", Integer.class)).isEqualTo(7);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM SCHEDULED_TASK WHERE CODE LIKE 'SCRAPE_RMR%' AND ENABLED", Integer.class)).isEqualTo(7);
    }

    @Test
    void otherBluegrassChartsAreRemoved() throws Exception {
        mvc.perform(get("/"))
                .andExpect(content().string(not(containsString("Bluegrass Unlimited"))))
                .andExpect(content().string(not(containsString("RMR Bluegrass"))));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM CHART WHERE CODE IN ('BU_TOP30', 'RMR_BLUEGRASS')", Integer.class)).isZero();
    }

    @Test
    void unknownSiteIs404() throws Exception {
        mvc.perform(get("/sites/{id}", 999999)).andExpect(status().isNotFound());
    }

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"UP\"")));
    }

}
