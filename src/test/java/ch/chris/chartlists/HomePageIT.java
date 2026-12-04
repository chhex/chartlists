package ch.chris.chartlists;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Smoke-Test: voller Context gegen echte Postgres, Migrationen laufen,
 * Startseite zeigt Status ("DB ok", Flyway V5), die drei Charts mit Site und Genres und den Link zu den Tasks.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HomePageIT extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void homePageShowsStatusAndCharts() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("DB ok")))
                .andExpect(content().string(containsString("5 – datenmodell refactoring")))
                .andExpect(content().string(containsString("Bluegrass Today Weekly")))
                .andExpect(content().string(containsString("Bluegrass Today Grassicana")))
                .andExpect(content().string(containsString("Bluegrass Today Gospel")))
                .andExpect(content().string(containsString("Americana")))
                .andExpect(content().string(containsString("WEEKLY")))
                .andExpect(content().string(containsString("Tasks-Seite")));
    }

    @Test
    void listsPageRenders() throws Exception {
        mvc.perform(get("/lists"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Alle Listen")));
    }

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"UP\"")));
    }

}
