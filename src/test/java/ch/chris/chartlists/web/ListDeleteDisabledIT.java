package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.list.ChartListRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Loeschen abgeschaltet: kein Button, POST wird mit 403 abgewiesen. */
@SpringBootTest(properties = "app.dev.allow-delete=false")
@AutoConfigureMockMvc
class ListDeleteDisabledIT extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChartListRepository lists;

    @Test
    void noButtonAndDeleteIsForbidden() throws Exception {
        long listId = ListDeleteIT.createList(jdbc, lists);

        mvc.perform(get("/lists/{id}", listId))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Liste löschen"))));

        mvc.perform(post("/lists/{id}/delete", listId))
                .andExpect(status().isForbidden());

        assertThat(lists.findById(listId)).isPresent();
    }

}
