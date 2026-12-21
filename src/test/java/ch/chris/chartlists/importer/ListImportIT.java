package ch.chris.chartlists.importer;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.playlist.PlaylistWriter;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Import with embargo against real Postgres; Spotify HTTP mocked. */
@SpringBootTest
@AutoConfigureMockMvc
class ListImportIT extends AbstractIntegrationTest {

    @MockitoBean SpotifyApi api;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SpotifyAccountRepository accounts;
    @Autowired PlaylistWriter writer;

    long chartId;

    private static final MockMultipartFile CSV = new MockMultipartFile("file", "list.csv", "text/csv",
            "Rank,Artist,Title\n1,Authentic Unlimited,City Of Angels\n2,Tim Stafford,Typhoon\n"
                    .getBytes(StandardCharsets.UTF_8));

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM CHART_LIST");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        jdbc.update("""
                UPDATE CHART_PLAYLIST SET EXTERNAL_ID = NULL, LAST_CHART_LIST_ID = NULL, LAST_TRACK_IDS = NULL,
                       TRACK_COUNT = NULL, LAST_WRITTEN_AT = NULL, ENABLED = true, SPOTIFY_ACCOUNT_ID = NULL""");
        accounts.deleteAll();
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));
        // Own import-only chart, removed again after each test (the DB is shared with the other ITs)
        jdbc.update("""
                INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
                SELECT 'TEST_IMPORT', 'Test Year-End List 2026', 'https://example.org/', 'IMPORT', 1, 'ONE_OFF', ID
                  FROM SITE WHERE NAME = 'Bluegrass Today'""");
        chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'TEST_IMPORT'", Long.class);
        jdbc.update("""
                INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
                SELECT ?, ID, true FROM MUSIC_SERVICE WHERE CODE = 'SPOTIFY'""", chartId);
        when(api.searchTracks(anyString(), anyString(), eq(10))).thenReturn(List.of());
        when(api.createPlaylist(eq("acc"), anyString(), anyString(), anyBoolean())).thenAnswer(inv ->
                new CreatedPlaylist("pl-import", inv.getArgument(1), Map.of()));
    }

    @AfterEach
    void removeTestChart() {
        jdbc.update("DELETE FROM CHART_LIST WHERE CHART_ID = ?", chartId);
        jdbc.update("DELETE FROM CHART_PLAYLIST WHERE CHART_ID = ?", chartId);
        jdbc.update("DELETE FROM CHART WHERE ID = ?", chartId);
    }

    @Test
    void formSuggestsNextFridayCentral() throws Exception {
        mvc.perform(get("/charts/{id}/import", chartId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Import list: Test Year-End List 2026")))
                .andExpect(content().string(containsString("value=\"08:00\"")))
                .andExpect(content().string(containsString("America/Chicago")));
    }

    @Test
    void embargoedListIsWrittenOnlyAfterRelease() throws Exception {
        mvc.perform(multipart("/charts/{id}/import", chartId).file(CSV)
                        .param("chartDate", "2026-12-28")
                        .param("releaseDate", "2099-12-28")
                        .param("releaseTime", "08:00")
                        .param("zone", "America/Chicago"))
                .andExpect(redirectedUrlPattern("/lists/*"))
                .andExpect(flash().attribute("success", containsString("imported with 2 songs. Embargoed until")));

        Long listId = jdbc.queryForObject("SELECT ID FROM CHART_LIST WHERE CHART_ID = ?", Long.class, chartId);
        assertThat(jdbc.queryForObject("SELECT ORIGIN FROM CHART_LIST WHERE ID = ?", String.class, listId))
                .isEqualTo("IMPORT");
        assertThat(jdbc.queryForObject("SELECT TITLE FROM CHART_LIST WHERE ID = ?", String.class, listId))
                .isEqualTo("Test Year-End List 2026");

        // Under embargo: neither the release run nor the regular playlist task shows it
        assertThat(writer.writeReleased()).isEmpty();
        assertThat(writer.writeAll().text()).contains("Test Year-End List 2026: no list yet");
        verify(api, never()).createPlaylist(any(), eq("Test Year-End List 2026"), any(), anyBoolean());

        jdbc.update("UPDATE CHART_LIST SET RELEASE_AT = now() - interval '1 minute' WHERE ID = ?", listId);

        assertThat(writer.writeReleased()).hasSize(1);
        verify(api).createPlaylist(eq("acc"), eq("Test Year-End List 2026"), contains("0 of 2 songs"),
                eq(true));
        assertThat(writer.writeReleased()).isEmpty();   // written once
    }

    @Test
    void sameDateNeedsReplace() throws Exception {
        mvc.perform(multipart("/charts/{id}/import", chartId).file(CSV).param("chartDate", "2026-12-28"))
                .andExpect(flash().attribute("success", containsString("Released right away.")));

        mvc.perform(multipart("/charts/{id}/import", chartId).file(CSV).param("chartDate", "2026-12-28"))
                .andExpect(redirectedUrlPattern("/charts/*/import"))
                .andExpect(flash().attribute("error", containsString("Tick \"replace\"")));

        mvc.perform(multipart("/charts/{id}/import", chartId).file(CSV).param("chartDate", "2026-12-28")
                        .param("replace", "true"))
                .andExpect(flash().attribute("success", containsString("replaced with 2 songs")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM CHART_LIST WHERE CHART_ID = ?", Integer.class, chartId))
                .isEqualTo(1);
    }

    @Test
    void jsonBringsItsOwnDateAndReleaseAndRoundTripsThroughTheExport() throws Exception {
        String body = """
                {"format":"chartlists.input/1","chart":"TEST_IMPORT","chartDate":"2026-12-28",
                 "releaseAt":"2099-12-28T08:00:00-06:00",
                 "entries":[{"rank":1,"artist":"Authentic Unlimited","title":"City Of Angels","label":"Billy Blue"},
                            {"rank":2,"previous":"NEW","artist":"Tim Stafford","title":"Typhoon"}]}""";
        MockMultipartFile file = new MockMultipartFile("file", "list.json", "application/json",
                body.getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/charts/{id}/import", chartId).file(file).param("chartDate", "2026-01-01"))
                .andExpect(redirectedUrlPattern("/lists/*"))
                .andExpect(flash().attribute("success", containsString("Chart date 2026-12-28 and release taken from the file")))
                .andExpect(flash().attribute("success", containsString("Embargoed until Mon 28.12.2099 08:00 (America/Chicago)")));
        Long listId = jdbc.queryForObject("SELECT ID FROM CHART_LIST WHERE CHART_ID = ?", Long.class, chartId);
        assertThat(jdbc.queryForObject("SELECT CHART_DATE FROM CHART_LIST WHERE ID = ?", java.sql.Date.class, listId)
                .toLocalDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 28));

        String exported = mvc.perform(get("/lists/{id}/input.json", listId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("TEST_IMPORT-2026-12-28.json")))
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode tree = new com.fasterxml.jackson.databind.ObjectMapper().readTree(exported);
        assertThat(ch.chris.chartlists.FormatSchemas.validate(ch.chris.chartlists.FormatSchemas.INPUT_1, tree)).isEmpty();
        assertThat(tree.get("entries").get(1).get("previous").asText()).isEqualTo("NEW");

        MockMultipartFile again = new MockMultipartFile("file", "again.json", "application/json",
                exported.getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/charts/{id}/import", chartId).file(again).param("chartDate", "2026-01-01")
                        .param("replace", "true"))
                .andExpect(flash().attribute("success", containsString("replaced with 2 songs")));
    }

    @Test
    void jsonForAnotherChartIsRefused() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "list.json", "application/json",
                "{\"format\":\"chartlists.input/1\",\"chart\":\"BGT_WEEKLY\",\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"
                        .getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/charts/{id}/import", chartId).file(file).param("chartDate", "2026-12-28"))
                .andExpect(flash().attribute("error", containsString("The file is for chart BGT_WEEKLY, not for TEST_IMPORT")));
    }

    @Test
    void badFileShowsTheReason() throws Exception {
        MockMultipartFile bad = new MockMultipartFile("file", "x.csv", "text/csv",
                "Name,Song\nA,a\n".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/charts/{id}/import", chartId).file(bad).param("chartDate", "2026-12-28"))
                .andExpect(flash().attribute("error", containsString("No header row")));
    }
}
