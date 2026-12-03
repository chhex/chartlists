package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyApi.Me;
import ch.chris.chartlists.spotify.SpotifyApi.TokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** OAuth-Ablauf und Testplaylist; die HTTP-Aufrufe zu Spotify sind gemockt. */
@SpringBootTest(properties = {
        "app.spotify.client-id=test-client",
        "app.spotify.client-secret=test-secret",
        "app.spotify.redirect-uri=http://127.0.0.1:8080/spotify/callback"})
@AutoConfigureMockMvc
class SpotifyPageIT extends AbstractIntegrationTest {

    @MockitoBean
    SpotifyApi api;

    @Autowired MockMvc mvc;
    @Autowired SpotifyAccountRepository accounts;

    @BeforeEach
    void reset() {
        accounts.delete();
        when(api.authorizeUrl(anyString()))
                .thenAnswer(inv -> "https://accounts.spotify.com/authorize?state=" + inv.getArgument(0));
    }

    @Test
    void notConnectedPageOffersConnect() throws Exception {
        mvc.perform(get("/spotify"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("konfiguriert")))
                .andExpect(content().string(containsString("nicht verbunden")))
                .andExpect(content().string(containsString("Mit Spotify verbinden")));
    }

    @Test
    void connectRedirectsToSpotifyAndRemembersState() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/spotify/connect").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("https://accounts.spotify.com/authorize?state=*"));
        assertThat(session.getAttribute(SpotifyController.STATE_ATTR)).isNotNull();
    }

    @Test
    void callbackWithWrongStateIsRejected() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SpotifyController.STATE_ATTR, "expected");

        mvc.perform(get("/spotify/callback").param("code", "c").param("state", "other").session(session))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attributeExists("error"));

        verify(api, never()).exchangeCode(anyString());
        assertThat(accounts.find()).isEmpty();
    }

    @Test
    void callbackWithErrorFromSpotifyIsShown() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SpotifyController.STATE_ATTR, "s");

        mvc.perform(get("/spotify/callback").param("error", "access_denied").param("state", "s").session(session))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("error", containsString("access_denied")));
    }

    @Test
    void callbackConnectsAndStoresAccount() throws Exception {
        when(api.exchangeCode("the-code"))
                .thenReturn(new TokenResponse("acc-1", "Bearer", SpotifyApi.SCOPES, 3600, "ref-1"));
        when(api.me("acc-1")).thenReturn(new Me("chris123", "Chris"));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SpotifyController.STATE_ATTR, "s1");

        mvc.perform(get("/spotify/callback").param("code", "the-code").param("state", "s1").session(session))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("success", containsString("Chris")));

        var account = accounts.find().orElseThrow();
        assertThat(account.spotifyUserId()).isEqualTo("chris123");
        assertThat(account.refreshToken()).isEqualTo("ref-1");
        assertThat(account.accessTokenValid()).isTrue();
        assertThat(session.getAttribute(SpotifyController.STATE_ATTR)).isNull();

        mvc.perform(get("/spotify"))
                .andExpect(content().string(containsString("verbunden: Chris")))
                .andExpect(content().string(containsString("Testplaylist anlegen")))
                .andExpect(content().string(containsString("Neu verbinden")));
    }

    @Test
    void testPlaylistUsesValidTokenWithoutRefresh() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1", OffsetDateTime.now().plusMinutes(30));
        when(api.createPlaylist(eq("acc-1"), startsWith("chartlists Test"), anyString(), eq(false)))
                .thenReturn(new CreatedPlaylist("pl1", "chartlists Test",
                        Map.of("spotify", "https://open.spotify.com/playlist/pl1")));

        mvc.perform(post("/spotify/test-playlist"))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attributeExists("success"))
                .andExpect(flash().attribute("playlistUrl", "https://open.spotify.com/playlist/pl1"));

        verify(api, never()).refresh(anyString());
    }

    @Test
    void expiredAccessTokenIsRefreshedAndOldRefreshTokenKept() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "old-acc", OffsetDateTime.now().minusMinutes(5));
        when(api.refresh("ref-1")).thenReturn(new TokenResponse("new-acc", "Bearer", SpotifyApi.SCOPES, 3600, null));
        when(api.createPlaylist(eq("new-acc"), anyString(), anyString(), eq(false)))
                .thenReturn(new CreatedPlaylist("pl2", "chartlists Test", Map.of()));

        mvc.perform(post("/spotify/test-playlist"))
                .andExpect(flash().attributeExists("success"));

        var account = accounts.find().orElseThrow();
        assertThat(account.accessToken()).isEqualTo("new-acc");
        assertThat(account.refreshToken()).isEqualTo("ref-1");
        assertThat(account.accessTokenValid()).isTrue();
    }

    @Test
    void disconnectDeletesAccount() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1", OffsetDateTime.now().plusMinutes(30));

        mvc.perform(post("/spotify/disconnect"))
                .andExpect(redirectedUrl("/spotify"));

        assertThat(accounts.find()).isEmpty();
    }

}
