package ch.chris.chartlists.task;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.chart.Fixtures;
import ch.chris.chartlists.chart.HtmlFetcher;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tasks-Seite mit Scheduler global aus (Default in Tests): Anzeige,
 * "Jetzt ausfuehren" inkl. Protokoll in task_run, Aktivieren/Deaktivieren.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TaskPageIT extends AbstractIntegrationTest {

    @MockitoBean
    HtmlFetcher fetcher;

    @MockitoBean
    SpotifyApi api;

    @Autowired SpotifyAccountRepository accounts;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM task_run");
        jdbc.update("DELETE FROM chart_list");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        jdbc.update("UPDATE scheduled_task SET enabled = true");
        accounts.deleteAll();
        jdbc.update("""
                UPDATE CHART_PLAYLIST SET EXTERNAL_ID = NULL, SPOTIFY_ACCOUNT_ID = NULL, LAST_CHART_LIST_ID = NULL,
                       LAST_TRACK_IDS = NULL, TRACK_COUNT = NULL, LAST_WRITTEN_AT = NULL, ENABLED = true""");
        // gekuerzte Fixture hat 7 Zeilen
        jdbc.update("UPDATE CHART SET MIN_ENTRIES = 5 WHERE CODE = 'BGT_WEEKLY'");
    }

    @AfterEach
    void restoreEnabled() {
        // andere Testklassen (TaskSchedulerIT) erwarten alle Tasks aktiv
        jdbc.update("UPDATE scheduled_task SET enabled = true");
    }

    @Test
    void showsAllTasksWithScheduleAndGlobalHint() throws Exception {
        mvc.perform(get("/tasks"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Scrape Weekly")))
                .andExpect(content().string(containsString("Scrape Grassicana")))
                .andExpect(content().string(containsString("Scrape Gospel")))
                .andExpect(content().string(containsString("täglich 09:15 + freitags 12–23 Uhr stündlich (:05)")))
                .andExpect(content().string(containsString("Scheduler global deaktiviert")))
                .andExpect(content().string(containsString("noch nie gelaufen")));
    }

    @Test
    void runNowCreatesListAndRecordsRun() throws Exception {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));

        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attributeExists("success"));

        Map<String, Object> run = jdbc.queryForMap(
                "SELECT trigger_type, outcome, chart_list_id, finished_at FROM task_run");
        assertThat(run.get("trigger_type")).isEqualTo("MANUAL");
        assertThat(run.get("outcome")).isEqualTo("CREATED");
        assertThat(run.get("chart_list_id")).isNotNull();
        assertThat(run.get("finished_at")).isNotNull();

        mvc.perform(get("/tasks"))
                .andExpect(content().string(containsString("neue Liste gespeichert")))
                .andExpect(content().string(containsString("Liste ansehen")));

        // zweiter Lauf: Duplikat-Schutz
        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run"))
                .andExpect(flash().attributeExists("info"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chart_list", Integer.class)).isEqualTo(1);
    }

    @Test
    void failedRunIsRecordedAndShown() throws Exception {
        when(fetcher.fetch(anyString()))
                .thenThrow(new UncheckedIOException("Abruf fehlgeschlagen: HTTP 403", new IOException("403")));

        mvc.perform(post("/tasks/SCRAPE_GOSPEL/run"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));

        Map<String, Object> run = jdbc.queryForMap("SELECT outcome, message FROM task_run");
        assertThat(run.get("outcome")).isEqualTo("FAILED");
        assertThat((String) run.get("message")).contains("403");

        mvc.perform(get("/tasks"))
                .andExpect(content().string(containsString("Abruf fehlgeschlagen: HTTP 403")));
    }

    @Test
    void disableAndEnableArePersisted() throws Exception {
        mvc.perform(post("/tasks/SCRAPE_GRASSICANA/disable"))
                .andExpect(redirectedUrl("/tasks"));
        assertThat(enabled("SCRAPE_GRASSICANA")).isFalse();

        mvc.perform(get("/tasks"))
                .andExpect(content().string(containsString("Aktivieren")))
                .andExpect(content().string(containsString("inaktiv")));

        mvc.perform(post("/tasks/SCRAPE_GRASSICANA/enable"))
                .andExpect(redirectedUrl("/tasks"));
        assertThat(enabled("SCRAPE_GRASSICANA")).isTrue();
    }

    @Test
    void runNowWorksEvenWhenTaskIsDisabled() throws Exception {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));
        jdbc.update("UPDATE scheduled_task SET enabled = false WHERE code = 'SCRAPE_WEEKLY'");

        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run"))
                .andExpect(flash().attributeExists("success"));
    }

    @Test
    void unknownTaskGivesErrorMessage() throws Exception {
        mvc.perform(post("/tasks/GIBTS_NICHT/run"))
                .andExpect(redirectedUrl("/tasks"))
                .andExpect(flash().attributeExists("error"));
    }

    private boolean enabled(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT enabled FROM scheduled_task WHERE code = ?", Boolean.class, code));
    }


    // --- new list: match and write right away ------------------------------------------------------------

    private String lastMessage() {
        return jdbc.queryForObject("SELECT message FROM task_run ORDER BY id DESC LIMIT 1", String.class);
    }

    @Test
    void newListIsMatchedAndItsPlaylistWrittenRightAway() throws Exception {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));
        long chris = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc",
                OffsetDateTime.now().plusHours(1));
        jdbc.update("""
                UPDATE CHART_PLAYLIST SET EXTERNAL_ID = 'plW', SPOTIFY_ACCOUNT_ID = ?
                 WHERE CHART_ID = (SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY')""", chris);
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenReturn(List.of());

        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run")).andExpect(flash().attributeExists("success"));

        assertThat(lastMessage()).contains("Einträgen gespeichert", "Matching: ", " gesucht: 0 sicher",
                "Playlist Bluegrass Today Weekly: geschrieben, 0 von ");
        verify(api, atLeastOnce()).searchTracks(eq("acc"), anyString(), eq(10));
        verify(api).replacePlaylistItems("acc", "plW", List.of());
    }

    @Test
    void playlistWithoutOwnerIsNotCreatedAsSideEffect() throws Exception {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenReturn(List.of());

        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run"));

        assertThat(lastMessage()).contains("Matching: ", " gesucht").doesNotContain("Playlist");
        verify(api, never()).createPlaylist(anyString(), anyString(), anyString(), anyBoolean());
    }

    @Test
    void failingFollowUpDoesNotFailTheScrape() throws Exception {
        when(fetcher.fetch(anyString())).thenReturn(Fixtures.load(Fixtures.BGT_WEEKLY));   // no account at all

        mvc.perform(post("/tasks/SCRAPE_WEEKLY/run")).andExpect(flash().attributeExists("success"));

        assertThat(jdbc.queryForObject("SELECT outcome FROM task_run", String.class)).isEqualTo("CREATED");
        assertThat(lastMessage()).contains("Matching fehlgeschlagen: Kein Spotify-Konto verbunden");
    }
}
