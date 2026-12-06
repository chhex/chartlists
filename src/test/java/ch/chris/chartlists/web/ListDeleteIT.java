package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Loeschen aktiv (Default app.dev.allow-delete=true). */
@SpringBootTest
@AutoConfigureMockMvc
class ListDeleteIT extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChartListRepository lists;

    long listId;

    /** Legt eine kleine Liste mit zwei Eintraegen fuer die Quelle BGT_WEEKLY an. */
    static long createList(JdbcTemplate jdbc, ChartListRepository lists) {
        jdbc.update("DELETE FROM chart_list");
        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY'", Long.class);
        long listId = lists.insertScrapedList(chartId, "Test-Liste", LocalDate.of(2026, 11, 27), "<html/>");
        lists.insertEntries(listId, List.of(
                new ParsedEntry(1, 1, false, "8", "A", "Song A", null, null, 10, java.util.Map.of("twoWeeksAgoRank", "15")),
                new ParsedEntry(2, 2, false, "D", "B", "Song B", null, null, 9, java.util.Map.of())));
        return listId;
    }

    @BeforeEach
    void setUp() {
        listId = createList(jdbc, lists);
    }

    @Test
    void detailShowsDeleteButton() throws Exception {
        mvc.perform(get("/lists/{id}", listId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Liste löschen")))
                // Spalte aus EXTRA erscheint, weil ein Eintrag einen Wert hat; Total fehlt, weil keiner einen hat
                .andExpect(content().string(containsString("title=\"Rang vor 2 Wochen\">2W</th>")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("title=\"Spins total\""))));
    }

    @Test
    void deleteRemovesListAndEntries() throws Exception {
        mvc.perform(post("/lists/{id}/delete", listId))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attributeExists("success"));

        assertThat(lists.findById(listId)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM CHART_ENTRY", Integer.class)).isZero();
    }

}
