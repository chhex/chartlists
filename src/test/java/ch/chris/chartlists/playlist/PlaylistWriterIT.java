package ch.chris.chartlists.playlist;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyApi.SpotifyApiException;
import ch.chris.chartlists.spotify.SpotifyApi.Track;
import ch.chris.chartlists.task.TaskRunner;
import ch.chris.chartlists.task.TaskTrigger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;

/** Playlist-Writer gegen echte Postgres; Spotify-HTTP gemockt. */
@SpringBootTest
@AutoConfigureMockMvc
class PlaylistWriterIT extends AbstractIntegrationTest {

    @MockitoBean SpotifyApi api;

    @Autowired PlaylistWriter writer;
    @Autowired MatchService matchService;
    @Autowired ChartListRepository lists;
    @Autowired SpotifyAccountRepository accounts;
    @Autowired TaskRunner taskRunner;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    long weeklyId;

    private static Track track(String id, String name, String artist) {
        return new Track(id, name, List.of(artist), "Album " + id, "2026-06-01", "ISRC" + id);
    }

    private static ParsedEntry entry(int pos, String artist, String title) {
        return new ParsedEntry(pos, pos, false, null, artist, title, "Label", null, 100, java.util.Map.of());
    }

    private long weekly(LocalDate date, ParsedEntry... entries) {
        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY'", Long.class);
        long id = lists.insertScrapedList(chartId, "Bluegrass Today Weekly Airplay Chart", date, "<html/>");
        lists.insertEntries(id, List.of(entries));
        return id;
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM CHART_LIST");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        jdbc.update("""
                UPDATE CHART_PLAYLIST SET EXTERNAL_ID = NULL, LAST_CHART_LIST_ID = NULL, LAST_TRACK_IDS = NULL,
                       TRACK_COUNT = NULL, LAST_WRITTEN_AT = NULL, ENABLED = true,
                       IS_PUBLIC = (CHART_ID IN (SELECT ID FROM CHART WHERE CODE LIKE 'BGT%'))""");  // wie nach den Migrationen
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));

        weeklyId = weekly(LocalDate.of(2026, 11, 27),
                entry(1, "Authentic Unlimited", "City Of Angels"),
                entry(2, "Ghost Band", "Nowhere Song"),
                entry(3, "Tim Stafford", "Typhoon"));

        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            if (q.contains("City Of Angels")) {
                return List.of(track("t1", "City of Angels", "Authentic Unlimited"));
            }
            if (q.contains("Typhoon")) {
                return List.of(track("t3", "Typhoon", "Tim Stafford"));
            }
            if (q.contains("Nowhere Song")) {
                return List.of(track("n1", "Nowhere Song", "Someone Else"));   // unsicher -> OPEN
            }
            return List.of();
        });
        when(api.createPlaylist(eq("acc"), anyString(), anyString(), anyBoolean())).thenAnswer(inv ->
                new CreatedPlaylist("pl1", inv.getArgument(1), Map.of("spotify", "https://open.spotify.com/playlist/pl1")));
        matchService.run(null, false);
    }

    private String externalId(String chartCode) {
        return jdbc.queryForObject("""
                SELECT P.EXTERNAL_ID FROM CHART_PLAYLIST P JOIN CHART C ON C.ID = P.CHART_ID WHERE C.CODE = ?""",
                String.class, chartCode);
    }

    @Test
    void firstRunCreatesPublicPlaylistWithValidMatchesInChartOrder() {
        PlaylistWriter.Summary s = writer.writeAll();

        verify(api).createPlaylist(eq("acc"), eq("Bluegrass Today Weekly · 27.11.2026"),
                contains("bluegrasstoday.com · Bluegrass Today Weekly Airplay Chart (bluegrasstoday.com/"), eq(true));
        verify(api).createPlaylist(any(), any(), contains("inoffiziell, automatisch erstellt · 2 von 3 Songs"), anyBoolean());
        verify(api).replacePlaylistItems("acc", "pl1", List.of("t1", "t3"));   // Nowhere Song ist OPEN
        assertThat(externalId("BGT_WEEKLY")).isEqualTo("pl1");
        assertThat(s.text()).contains("Bluegrass Today Weekly: neu angelegt, 2 von 3 Songs")
                .contains("Bluegrass Today Gospel: noch keine Liste");
    }

    @Test
    void secondRunWithoutChangesWritesNothing() {
        writer.writeAll();
        PlaylistWriter.Summary s = writer.writeAll();

        assertThat(s.text()).contains("Bluegrass Today Weekly: unverändert");
        verify(api, times(1)).replacePlaylistItems(anyString(), anyString(), anyList());
        verify(api, never()).updatePlaylistDetails(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void approvedSongIsAddedOnNextRun() {
        writer.writeAll();
        jdbc.update("""
                UPDATE SEARCH_MATCH SET STATUS = 'APPROVED', EXTERNAL_ID = 'n1'
                 WHERE SEARCH_BASIS_ID = (SELECT ID FROM SEARCH_BASIS WHERE KEY_TITLE = 'nowhere song')""");

        writer.writeAll();

        verify(api).updatePlaylistDetails(eq("acc"), eq("pl1"), eq("Bluegrass Today Weekly · 27.11.2026"),
                contains("3 von 3 Songs"));
        verify(api).replacePlaylistItems("acc", "pl1", List.of("t1", "n1", "t3"));
    }

    @Test
    void privatePlaylistIsCreatedPrivate() {
        jdbc.update("UPDATE CHART_PLAYLIST SET IS_PUBLIC = false");

        writer.writeAll();

        verify(api).createPlaylist(eq("acc"), anyString(), anyString(), eq(false));
    }

    @Test
    void newWeekRenamesSamePlaylist() {
        writer.writeAll();
        weekly(LocalDate.of(2026, 12, 4), entry(1, "Tim Stafford", "Typhoon"));
        matchService.run(null, false);

        writer.writeAll();

        verify(api, times(1)).createPlaylist(any(), any(), any(), anyBoolean());
        verify(api).updatePlaylistDetails(eq("acc"), eq("pl1"), eq("Bluegrass Today Weekly · 04.12.2026"),
                contains("1 von 1 Songs"));
        verify(api).replacePlaylistItems("acc", "pl1", List.of("t3"));
    }

    @Test
    void deletedPlaylistIsRecreated() {
        writer.writeAll();
        jdbc.update("UPDATE CHART_PLAYLIST SET LAST_TRACK_IDS = 'x'");   // Aenderung erzwingen
        doThrow(new SpotifyApiException("Playlist-Details ändern", HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], null)))
                .when(api).updatePlaylistDetails(anyString(), eq("pl1"), anyString(), anyString());
        when(api.createPlaylist(eq("acc"), anyString(), anyString(), anyBoolean())).thenAnswer(inv ->
                new CreatedPlaylist("pl2", inv.getArgument(1), Map.of()));

        PlaylistWriter.Summary s = writer.writeAll();

        assertThat(externalId("BGT_WEEKLY")).isEqualTo("pl2");
        assertThat(s.text()).contains("Bluegrass Today Weekly: neu angelegt");
        verify(api).replacePlaylistItems("acc", "pl2", List.of("t1", "t3"));
    }

    @Test
    void spotifyErrorIsReportedAndOtherChartsContinue() {
        doThrow(new SpotifyApiException("Playlist-Inhalt ersetzen", HttpClientErrorException.create(
                HttpStatus.FORBIDDEN, "Forbidden", HttpHeaders.EMPTY, new byte[0], null)))
                .when(api).replacePlaylistItems(anyString(), anyString(), anyList());

        PlaylistWriter.Summary s = writer.writeAll();

        assertThat(s.failed()).isTrue();
        assertThat(s.text()).contains("Bluegrass Today Weekly: Fehler").contains("403")
                .contains("Bluegrass Today Gospel: noch keine Liste");
        // nicht als geschrieben vermerkt -> naechster Lauf versucht es erneut
        assertThat(jdbc.queryForObject("SELECT count(*) FROM CHART_PLAYLIST WHERE LAST_WRITTEN_AT IS NOT NULL",
                Integer.class)).isZero();
    }

    @Test
    void taskRunsWriter() {
        TaskRunner.RunResult r = taskRunner.run("WRITE_SPOTIFY", TaskTrigger.MANUAL);

        assertThat(r.outcome()).isEqualTo("DONE");
        assertThat(r.message()).contains("neu angelegt");
    }

    @Test
    void matchingTaskIsNowEnabled() {
        assertThat(jdbc.queryForObject("SELECT ENABLED FROM SCHEDULED_TASK WHERE CODE = 'MATCH_SPOTIFY'",
                Boolean.class)).isTrue();
    }

    @Test
    void buttonWritesCurrentListOnly() throws Exception {
        mvc.perform(post("/lists/{id}/playlist", weeklyId))
                .andExpect(flash().attribute("success", containsString("neu angelegt")));

        long newer = weekly(LocalDate.of(2026, 12, 4), entry(1, "Tim Stafford", "Typhoon"));
        mvc.perform(post("/lists/{id}/playlist", weeklyId))
                .andExpect(flash().attribute("error", containsString("Nur die aktuelle Liste")));
        mvc.perform(get("/lists/{id}", newer))
                .andExpect(content().string(containsString("Jetzt in Playlist schreiben")));
        mvc.perform(get("/lists/{id}", weeklyId))
                .andExpect(content().string(containsString("ältere Liste")));
    }

    @Test
    void homeShowsPlaylists() throws Exception {
        writer.writeAll();
        mvc.perform(get("/"))
                .andExpect(content().string(containsString("2 Songs ↗")))
                .andExpect(content().string(containsString("https://open.spotify.com/playlist/pl1")));
    }
}
