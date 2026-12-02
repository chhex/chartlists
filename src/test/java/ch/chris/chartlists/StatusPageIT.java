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
 * Smoke-Test: voller Context gegen echte Postgres, Flyway-Migration laeuft,
 * Statusseite meldet "DB ok" und Flyway-Version 1.
 */
@SpringBootTest
@AutoConfigureMockMvc
class StatusPageIT extends AbstractIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void statusPageShowsDbOkAndFlywayVersion() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("DB ok")))
                .andExpect(content().string(containsString("1 – baseline")));
    }

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"UP\"")));
    }

}
