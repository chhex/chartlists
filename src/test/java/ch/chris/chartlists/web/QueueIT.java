package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.list.ChartListRepository;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.Track;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Approval-Queue und Entscheide von Hand; Spotify-HTTP gemockt, echte Postgres. */
@SpringBootTest
@AutoConfigureMockMvc
class QueueIT extends AbstractIntegrationTest {

    @MockitoBean SpotifyApi api;

    @Autowired MatchService matchService;
    @Autowired ChartListRepository lists;
    @Autowired SpotifyAccountRepository accounts;
    long chrisId;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    long weeklyId;
    long gospelId;

    private static Track track(String id, String name, String artist) {
        return new Track(id, name, List.of(artist), "Album " + id, "2026-06-01", "ISRC" + id);
    }

    private static ParsedEntry entry(int pos, String artist, String title) {
        return new ParsedEntry(pos, pos, false, null, artist, title, "Label", null, 100, java.util.Map.of());
    }

    private long list(String chartCode, LocalDate date, ParsedEntry... entries) {
        Long chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = ?", Long.class, chartCode);
        long id = lists.insertScrapedList(chartId, chartCode + " " + date, date, "<html/>");
        lists.insertEntries(id, List.of(entries));
        return id;
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM CHART_LIST");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        accounts.deleteAll();   // shared DB: other ITs may leave further accounts behind
        chrisId = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));

        weeklyId = list("BGT_WEEKLY", LocalDate.of(2026, 11, 27),
                entry(1, "Authentic Unlimited", "City Of Angels"),
                entry(2, "Ghost Band", "Nowhere Song"));
        gospelId = list("BGT_GOSPEL", LocalDate.of(2026, 11, 27),
                entry(5, "Ghost Band", "Nowhere Song"));

        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            if (q.contains("City Of Angels")) {
                return List.of(track("t1", "City of Angels", "Authentic Unlimited"));
            }
            if (q.contains("Ghost Band Official")) {
                return List.of(track("n2", "Nowhere Song", "Ghost Band Official"));
            }
            if (q.contains("Nowhere Song")) {
                return List.of(track("n1", "Nowhere Song", "Someone Else"));
            }
            return List.of();
        });
        matchService.run(null, false);
    }

    private long basisId(String keyTitle) {
        return jdbc.queryForObject("SELECT ID FROM SEARCH_BASIS WHERE KEY_TITLE = ?", Long.class, keyTitle);
    }

    private String matchStatus(String keyTitle) {
        return jdbc.queryForObject("""
                SELECT M.STATUS FROM SEARCH_MATCH M WHERE M.SEARCH_BASIS_ID = ?""", String.class, basisId(keyTitle));
    }

    private String matchExternalId(String keyTitle) {
        return jdbc.queryForObject("""
                SELECT M.EXTERNAL_ID FROM SEARCH_MATCH M WHERE M.SEARCH_BASIS_ID = ?""", String.class, basisId(keyTitle));
    }

    private long resultId(String externalId) {
        return jdbc.queryForObject("SELECT max(ID) FROM CHART_ENTRY_SEARCH_RESULT WHERE EXTERNAL_ID = ?",
                Long.class, externalId);
    }

    @Test
    void queueShowsOpenSongOnceWithAllChartsAndNavBadge() throws Exception {
        mvc.perform(get("/queue"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nowhere Song")))
                .andExpect(content().string(containsString("Bluegrass Today Weekly #2")))
                .andExpect(content().string(containsString("Bluegrass Today Gospel #5")))
                .andExpect(content().string(not(containsString("City Of Angels"))))   // AUTO
                .andExpect(content().string(containsString("class=\"badge\">1<")));
    }

    @Test
    void onlyCurrentListsCount() throws Exception {
        // neuere Weekly-Liste ohne den offenen Song -> Weekly zaehlt nicht mehr, Gospel schon
        list("BGT_WEEKLY", LocalDate.of(2026, 12, 4), entry(1, "Authentic Unlimited", "City Of Angels"));

        mvc.perform(get("/queue"))
                .andExpect(content().string(not(containsString("Bluegrass Today Weekly #2"))))
                .andExpect(content().string(containsString("Bluegrass Today Gospel #5")));
    }

    @Test
    void approveCandidate() throws Exception {
        mvc.perform(post("/matches/{b}/approve", basisId("nowhere song"))
                        .param("resultId", String.valueOf(resultId("n1"))).param("back", "/queue"))
                .andExpect(redirectedUrl("/queue"))
                .andExpect(flash().attributeExists("success"));

        assertThat(matchStatus("nowhere song")).isEqualTo("APPROVED");
        assertThat(matchExternalId("nowhere song")).isEqualTo("n1");
        mvc.perform(get("/queue")).andExpect(content().string(containsString("Nichts offen")));
    }

    @Test
    void approveRejectsCandidateOfAnotherSong() throws Exception {
        mvc.perform(post("/matches/{b}/approve", basisId("nowhere song"))
                        .param("resultId", String.valueOf(resultId("t1"))))
                .andExpect(flash().attributeExists("error"));

        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");
    }

    @Test
    void manualLink() throws Exception {
        mvc.perform(post("/matches/{b}/link", basisId("nowhere song"))
                        .param("link", "https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC?si=x"))
                .andExpect(flash().attributeExists("success"));

        assertThat(matchStatus("nowhere song")).isEqualTo("MANUAL_LINK");
        assertThat(matchExternalId("nowhere song")).isEqualTo("4uLU6hMCjMI75M1A2tKUQC");
    }

    @Test
    void manualLinkRejectsGarbage() throws Exception {
        mvc.perform(post("/matches/{b}/link", basisId("nowhere song")).param("link", "keine Ahnung"))
                .andExpect(flash().attributeExists("error"));

        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");
    }

    @Test
    void correctSearchTermsAndSearchAgain() throws Exception {
        long b = basisId("nowhere song");
        mvc.perform(post("/matches/{b}/correct", b)
                        .param("artist", "Ghost Band Official").param("title", "Nowhere Song"))
                .andExpect(flash().attributeExists("success"));

        assertThat(jdbc.queryForObject("SELECT SEARCH_ARTIST FROM SEARCH_BASIS WHERE ID = ?", String.class, b))
                .isEqualTo("Ghost Band Official");
        assertThat(jdbc.queryForObject("SELECT CORRECTED FROM SEARCH_BASIS WHERE ID = ?", Boolean.class, b)).isTrue();
        assertThat(jdbc.queryForObject("SELECT KEY_ARTIST FROM SEARCH_BASIS WHERE ID = ?", String.class, b))
                .isEqualTo("ghost band");   // Schluessel bleibt
        assertThat(matchStatus("nowhere song")).isEqualTo("AUTO");
        assertThat(matchExternalId("nowhere song")).isEqualTo("n2");
    }

    @Test
    void skipThisWeekAndUndo() throws Exception {
        mvc.perform(post("/queue/{b}/skip", basisId("nowhere song")))
                .andExpect(flash().attribute("info", containsString("2 Einträge")));
        mvc.perform(get("/queue")).andExpect(content().string(containsString("Nichts offen")));
        assertThat(matchStatus("nowhere song")).isEqualTo("OPEN");   // Entscheid unveraendert

        long entryId = jdbc.queryForObject(
                "SELECT ID FROM CHART_ENTRY WHERE CHART_LIST_ID = ? AND SONG_TITLE = 'Nowhere Song'", Long.class, gospelId);
        mvc.perform(get("/lists/{id}", gospelId)).andExpect(content().string(containsString("diese Woche ausgelassen")));
        mvc.perform(post("/entries/{id}/unskip", entryId).param("back", "/lists/" + gospelId + "#e" + entryId))
                .andExpect(redirectedUrl("/lists/" + gospelId + "#e" + entryId));
        mvc.perform(get("/queue")).andExpect(content().string(containsString("Bluegrass Today Gospel #5")));
    }

    @Test
    void resetAutoPutsSongIntoQueue() throws Exception {
        mvc.perform(post("/matches/{b}/reset", basisId("city of angels")).param("back", "/lists/" + weeklyId))
                .andExpect(redirectedUrl("/lists/" + weeklyId));

        assertThat(matchStatus("city of angels")).isEqualTo("OPEN");
        assertThat(matchExternalId("city of angels")).isNull();
        mvc.perform(get("/queue")).andExpect(content().string(containsString("City Of Angels")));
    }

    @Test
    void listDetailOffersActions() throws Exception {
        mvc.perform(get("/lists/{id}", weeklyId))
                .andExpect(content().string(containsString("Korrigieren &amp; neu suchen")))
                .andExpect(content().string(containsString("↩️ Zurücksetzen")))
                .andExpect(content().string(containsString("✏️ Link übernehmen")));
    }

    @Test
    void foreignBackTargetsAreIgnored() throws Exception {
        mvc.perform(post("/queue/{b}/skip", basisId("nowhere song")).param("back", "//evil.example/x"))
                .andExpect(redirectedUrl("/queue"));
        mvc.perform(post("/entries/{id}/unskip", 1).param("back", "https://evil.example"))
                .andExpect(redirectedUrl("/queue"));
    }
}
