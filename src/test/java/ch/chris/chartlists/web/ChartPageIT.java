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
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Chart page against real Postgres; Spotify search mocked. */
@SpringBootTest
@AutoConfigureMockMvc
class ChartPageIT extends AbstractIntegrationTest {

    @MockitoBean SpotifyApi api;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChartListRepository lists;
    @Autowired MatchService matchService;
    @Autowired SpotifyAccountRepository accounts;

    long chartId;

    private static ParsedEntry entry(int rank, String previous, String artist, String title) {
        return new ParsedEntry(rank, rank, false, previous, artist, title, "Label " + rank, null, 100, Map.of());
    }

    private long weekly(LocalDate date, ParsedEntry... entries) {
        long id = lists.insertScrapedList(chartId, "Bluegrass Today Weekly Airplay Chart – " + date, date, "<html/>");
        lists.insertEntries(id, List.of(entries));
        return id;
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM CHART_LIST");
        jdbc.update("DELETE FROM SEARCH_BASIS");
        jdbc.update("""
                UPDATE CHART_PLAYLIST SET EXTERNAL_ID = NULL, LAST_CHART_LIST_ID = NULL, LAST_TRACK_IDS = NULL,
                       TRACK_COUNT = NULL, LAST_WRITTEN_AT = NULL, ENABLED = true, SPOTIFY_ACCOUNT_ID = NULL,
                       MAX_RANK = NULL""");
        accounts.deleteAll();
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref", "acc", OffsetDateTime.now().plusHours(1));
        chartId = jdbc.queryForObject("SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY'", Long.class);

        weekly(LocalDate.of(2026, 12, 18),
                entry(1, "2", "Authentic Unlimited", "City Of Angels"),
                entry(2, "NEW", "Ghost Band", "Nowhere Song"),
                entry(3, "1", "Tim Stafford", "Typhoon"));
        when(api.searchTracks(eq("acc"), anyString(), eq(10))).thenAnswer(inv -> {
            String q = inv.getArgument(1);
            if (q.contains("City Of Angels")) {
                return List.of(new Track("t1", "City of Angels", List.of("Authentic Unlimited"), "A", "2026-06-01", "I1"));
            }
            if (q.contains("Typhoon")) {
                return List.of(new Track("t3", "Typhoon", List.of("Tim Stafford"), "A", "2026-06-01", "I3"));
            }
            return List.of();
        });
        matchService.run(null, false);
    }

    @Test
    void showsCurrentListWithPlayButtonsForFoundSongs() throws Exception {
        jdbc.update("UPDATE CHART_PLAYLIST SET EXTERNAL_ID = 'pl1' WHERE CHART_ID = ?", chartId);

        mvc.perform(get("/charts/BGT_WEEKLY/page"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bluegrass Today Weekly Airplay Chart – 2026-12-18")))
                .andExpect(content().string(containsString("2 of 3 songs on Spotify")))
                .andExpect(content().string(containsString("data-uri=\"spotify:playlist:pl1\"")))
                .andExpect(content().string(containsString("data-uri=\"spotify:track:t1\"")))
                .andExpect(content().string(containsString("data-uri=\"spotify:track:t3\"")))
                .andExpect(content().string(containsString("Not found on Spotify")))
                .andExpect(content().string(containsString("embed/iframe-api/v1")));
    }

    @Test
    void embargoedListIsNotShownAndLimitApplies() throws Exception {
        long embargoed = weekly(LocalDate.of(2026, 12, 25), entry(1, "1", "Someone", "Future Song"));
        jdbc.update("UPDATE CHART_LIST SET RELEASE_AT = now() + interval '1 day' WHERE ID = ?", embargoed);
        jdbc.update("UPDATE CHART_PLAYLIST SET MAX_RANK = 2 WHERE CHART_ID = ?", chartId);

        mvc.perform(get("/charts/BGT_WEEKLY/page"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Future Song"))))
                .andExpect(content().string(containsString("City Of Angels")))
                .andExpect(content().string(not(containsString("Typhoon"))))
                // without playlist the player starts with the first found track
                .andExpect(content().string(containsString("id=\"embed\" data-uri=\"spotify:track:t1\"")));
    }

    @Test
    void chartWithoutListAndUnknownChart() throws Exception {
        jdbc.update("DELETE FROM CHART_LIST");
        mvc.perform(get("/charts/BGT_WEEKLY/page"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No list yet.")))
                .andExpect(content().string(not(containsString("iframe-api"))));
        mvc.perform(get("/charts/NOPE/page")).andExpect(status().isNotFound());
    }
}
