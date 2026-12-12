package ch.chris.chartlists.match;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Matching-Ablauf gegen echte Postgres; nur die Spotify-HTTP-Aufrufe sind gemockt. */
@SpringBootTest
@AutoConfigureMockMvc
class MatchServiceIT extends AbstractIntegrationTest {

    @MockitoBean SpotifyApi api;

    @Autowired MatchService matchService;
    @Autowired SearchBasisLinker linker;
    @Autowired ChartListRepository lists;
    @Autowired SpotifyAccountRepository accounts;
    long chrisId;
    @Autowired TaskRunner taskRunner;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    long listId;

    private static Track track(String id, String name, String artist, String date) {
        return new Track(id, name, List.of(artist), "Album " + id, date, "ISRC" + id);
    }

    private static ParsedEntry entry(int pos, String artist, String title) {
        return new ParsedEntry(pos, pos, false, null, artist, title, "Label", null, 100, java.util.Map.of());
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM CHART_LIST");          // Eintraege per Cascade
        jdbc.update("DELETE FROM SEARCH_BASIS");        // Suchen + Treffer per Cascade
        accounts.deleteAll();   // shared DB: other ITs may leave further accounts behind
        chrisId = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));

        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY'", Long.class);
        listId = lists.insertScrapedList(chartId, "Test", LocalDate.of(2026, 11, 27), "<html/>");
        lists.insertEntries(listId, List.of(
                entry(1, "Authentic Unlimited", "City Of Angels"),
                entry(2, "Ghost Band", "Nowhere Song"),
                entry(3, "Tim Stafford", "Typhoon (featuring Dudley Connell)")));

        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            if (q.contains("City Of Angels")) {
                return List.of(track("old", "City of Angels", "Other Band", "1990"),
                        track("t1", "City of Angels", "Authentic Unlimited", "2026-06-12"));
            }
            if (q.contains("Typhoon")) {
                return List.of(track("t3", "Typhoon (feat. Dudley Connell)", "Tim Stafford", "2026"));
            }
            return List.of();
        });
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    @Test
    void searchesRanksAndStoresCandidates() {
        MatchService.Summary s = matchService.run(null, false);

        assertThat(s.searched()).isEqualTo(3);
        assertThat(s.sure()).isEqualTo(2);
        assertThat(s.none()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM CHART_ENTRY_SEARCH")).isEqualTo(3);

        // bester Treffer auf Rang 1, auch wenn Spotify ihn als zweiten geliefert hat
        String best = jdbc.queryForObject("""
                SELECT R.EXTERNAL_ID FROM CHART_ENTRY_SEARCH_RESULT R
                  JOIN CHART_ENTRY_SEARCH S ON S.ID = R.CHART_ENTRY_SEARCH_ID
                 WHERE S.SEARCH_TERM LIKE '%City Of Angels%' AND R.RANK = 1""", String.class);
        assertThat(best).isEqualTo("t1");

        // nichts gefunden: beide Queries versucht, Lauf mit 0 Treffern protokolliert
        verify(api).searchTracks("acc", "Nowhere Song Ghost Band", 10);
        assertThat(count("SELECT count(*) FROM CHART_ENTRY_SEARCH WHERE SEARCH_RESULT_COUNT = 0 AND BEST_MATCH_SCORE IS NULL"))
                .isEqualTo(1);
    }

    @Test
    void secondRunSearchesNothingButForceSearchesAgain() {
        matchService.run(null, false);

        assertThat(matchService.run(null, false).searched()).isZero();
        assertThat(matchService.run(listId, true).searched()).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM CHART_ENTRY_SEARCH")).isEqualTo(6);
    }

    @Test
    void sameSongInAnotherListReusesSearchBasis() {
        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_GRASSICANA'", Long.class);
        long other = lists.insertScrapedList(chartId, "Test 2", LocalDate.of(2026, 11, 20), "<html/>");
        lists.insertEntries(other, List.of(entry(1, "The Authentic Unlimited", "City of Angels")));

        linker.linkUnlinkedEntries();

        assertThat(count("SELECT count(*) FROM SEARCH_BASIS")).isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT FIRST_SEEN FROM SEARCH_BASIS WHERE KEY_TITLE = 'city of angels'", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 11, 20));
    }

    @Test
    void rateLimitStopsAndIsRetriedNextRun() {
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenThrow(new SpotifyApiException("Suche",
                HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests",
                        HttpHeaders.EMPTY, new byte[0], null)));

        MatchService.Summary s = matchService.run(null, false);

        assertThat(s.stoppedByRateLimit()).isTrue();
        assertThat(s.searched()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM CHART_ENTRY_SEARCH WHERE ERROR_MESSAGE LIKE '%429%'")).isEqualTo(1);

        // die fehlerhafte Basis gilt als "noch zu suchen"
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenReturn(List.of());
        assertThat(matchService.run(null, false).searched()).isEqualTo(3);
    }

    @Test
    void listDetailShowsBestMatchAndSummary() throws Exception {
        matchService.run(null, false);

        mvc.perform(get("/lists/{id}", listId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Spotify (bester Treffer)")))
                .andExpect(content().string(containsString("https://open.spotify.com/track/t1")))
                .andExpect(content().string(containsString("🟢 2 sicher")))
                .andExpect(content().string(containsString("nichts gefunden")));
    }

    @Test
    void matchTaskRunsViaTaskRunner() {
        TaskRunner.RunResult r = taskRunner.run("MATCH_SPOTIFY", TaskTrigger.MANUAL);

        assertThat(r.outcome()).isEqualTo("DONE");
        assertThat(r.message()).contains("3 gesucht");
    }

    @Test
    void andInArtistIsRetriedWithAmpersand() {
        long other = otherList(entry(1, "Brad Kaylor And Mineral Bluff Revue", "Oh, Athena"));
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            return q.contains("artist:\"Brad Kaylor & Mineral Bluff Revue\"")
                    ? List.of(track("ath", "Oh, Athena", "Brad Kaylor & Mineral Bluff Revue", "2026-08-01"))
                    : List.of();
        });

        MatchService.Summary s = matchService.run(other, false);

        assertThat(s.sure()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT SEARCH_TERM FROM CHART_ENTRY_SEARCH", String.class))
                .isEqualTo("track:\"Oh, Athena\" artist:\"Brad Kaylor & Mineral Bluff Revue\"");
        // sicher nach Versuch 2 -> Titel-allein und Freitext werden nicht mehr gefragt
        verify(api, never()).searchTracks("acc", "track:\"Oh, Athena\"", 10);
    }

    @Test
    void titleOnlyFallbackWhenArtistFilterFindsNothing() {
        long other = otherList(entry(1, "Rhonda Vincent", "Like I Do"));
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            return q.equals("track:\"Like I Do\"")
                    ? List.of(track("x", "Like I Do", "Someone Else", "2019"),
                              track("rv", "Like I Do", "Rhonda Vincent & The Rage", "2026"))
                    : List.of();
        });

        matchService.run(other, false);

        assertThat(jdbc.queryForObject("""
                SELECT R.EXTERNAL_ID FROM CHART_ENTRY_SEARCH_RESULT R WHERE R.RANK = 1""", String.class))
                .isEqualTo("rv");
        assertThat(jdbc.queryForObject("SELECT SEARCH_TERM FROM CHART_ENTRY_SEARCH", String.class))
                .isEqualTo("track:\"Like I Do\"");
    }

    private long otherList(ParsedEntry e) {
        jdbc.update("DELETE FROM CHART_LIST");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_GOSPEL'", Long.class);
        long id = lists.insertScrapedList(chartId, "Test 3", LocalDate.of(2026, 11, 27), "<html/>");
        lists.insertEntries(id, List.of(e));
        return id;
    }

    // ---- SEARCH_MATCH --------------------------------------------------------------------------

    private String matchStatus(String keyTitle) {
        return jdbc.queryForObject("""
                SELECT M.STATUS FROM SEARCH_MATCH M JOIN SEARCH_BASIS B ON B.ID = M.SEARCH_BASIS_ID
                 WHERE B.KEY_TITLE = ?""", String.class, keyTitle);
    }

    private String externalId(String keyTitle) {
        return jdbc.queryForObject("""
                SELECT M.EXTERNAL_ID FROM SEARCH_MATCH M JOIN SEARCH_BASIS B ON B.ID = M.SEARCH_BASIS_ID
                 WHERE B.KEY_TITLE = ?""", String.class, keyTitle);
    }

    private static SpotifyApiException forbidden() {
        return new SpotifyApiException("Suche", HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden",
                HttpHeaders.EMPTY, new byte[0], null));
    }

    @Test
    void searchCreatesMatchWithStatus() {
        matchService.run(null, false);

        assertThat(count("SELECT count(*) FROM SEARCH_MATCH")).isEqualTo(3);
        assertThat(matchStatus("city of angels")).isEqualTo("AUTO");
        assertThat(externalId("city of angels")).isEqualTo("t1");
        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");
        assertThat(externalId("nowhere song")).isNull();
        // AUTO zeigt auf den gespeicherten besten Treffer
        assertThat(count("""
                SELECT count(*) FROM SEARCH_MATCH M JOIN CHART_ENTRY_SEARCH_RESULT R
                  ON R.ID = M.CHART_ENTRY_SEARCH_RESULT_ID WHERE R.RANK = 1 AND R.EXTERNAL_ID = M.EXTERNAL_ID"""))
                .isEqualTo(2);
    }

    @Test
    void errorOnlyWithoutExistingMatchAndIsRetried() {
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenThrow(forbidden());
        matchService.run(null, false);
        assertThat(count("SELECT count(*) FROM SEARCH_MATCH WHERE STATUS = 'ERROR'")).isEqualTo(3);

        // ERROR gilt als "noch zu suchen"; eine erfolgreiche Suche loest ERROR ab
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenReturn(
                List.of(track("t1", "City of Angels", "Authentic Unlimited", "2026")));
        assertThat(matchService.run(null, false).searched()).isEqualTo(3);
        assertThat(matchStatus("city of angels")).isEqualTo("AUTO");
        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");
    }

    @Test
    void errorNeverOverwritesExistingMatch() {
        matchService.run(null, false);
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenThrow(forbidden());

        matchService.run(listId, true);

        assertThat(matchStatus("city of angels")).isEqualTo("AUTO");
        assertThat(externalId("city of angels")).isEqualTo("t1");
        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");
    }

    @Test
    void autoStaysAutoWhenResearchIsOnlyUncertain() {
        matchService.run(null, false);
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenReturn(List.of());

        matchService.run(listId, true);

        assertThat(matchStatus("city of angels")).isEqualTo("AUTO");
        assertThat(externalId("city of angels")).isEqualTo("t1");
    }

    @Test
    void manualDecisionsAreNeverTouchedByMatcher() {
        matchService.run(null, false);
        jdbc.update("""
                UPDATE SEARCH_MATCH SET STATUS = 'MANUAL_LINK', EXTERNAL_ID = 'mine', CHART_ENTRY_SEARCH_RESULT_ID = NULL
                 WHERE SEARCH_BASIS_ID = (SELECT ID FROM SEARCH_BASIS WHERE KEY_TITLE = 'city of angels')""");
        jdbc.update("""
                UPDATE SEARCH_MATCH SET STATUS = 'APPROVED', EXTERNAL_ID = 'picked'
                 WHERE SEARCH_BASIS_ID = (SELECT ID FROM SEARCH_BASIS WHERE KEY_TITLE = 'nowhere song')""");

        matchService.run(listId, true);

        assertThat(matchStatus("city of angels")).isEqualTo("MANUAL_LINK");
        assertThat(externalId("city of angels")).isEqualTo("mine");
        assertThat(matchStatus("nowhere song")).isEqualTo("APPROVED");
        assertThat(externalId("nowhere song")).isEqualTo("picked");
    }

    @Test
    void validStatusRequiresExternalId() {
        matchService.run(null, false);
        assertThatThrownBy(() -> jdbc.update("UPDATE SEARCH_MATCH SET STATUS = 'APPROVED' WHERE EXTERNAL_ID IS NULL"))
                .hasMessageContaining("ck_search_match_external_id");
    }

    @Test
    void listDetailShowsMatchStatus() throws Exception {
        matchService.run(null, false);

        mvc.perform(get("/lists/{id}", listId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("✔︎ auto")))
                .andExpect(content().string(containsString("⏳ offen")))
                .andExpect(content().string(containsString("✔︎ 2 auto")))
                .andExpect(content().string(containsString("⏳ 1 offen")));
    }

    @Test
    void withoutSpotifyAccountMatchingFailsClearly() {
        accounts.deleteAll();
        assertThatThrownBy(() -> matchService.run(null, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Kein Spotify-Konto");
    }

}
