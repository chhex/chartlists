package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import ch.chris.chartlists.spotify.InvitationRepository;
import ch.chris.chartlists.spotify.SpotifyAccountRepository;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyApi.Me;
import ch.chris.chartlists.spotify.SpotifyApi.TokenResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** OAuth flow, several accounts, invitations; the HTTP calls to Spotify are mocked. */
@SpringBootTest(properties = {
        "app.spotify.client-id=test-client",
        "app.spotify.client-secret=test-secret",
        "app.spotify.redirect-uri=https://playlists.example.com/spotify/callback"})
@AutoConfigureMockMvc
class SpotifyPageIT extends AbstractIntegrationTest {

    @MockitoBean
    SpotifyApi api;

    @Autowired MockMvc mvc;
    @Autowired SpotifyAccountRepository accounts;
    @Autowired InvitationRepository invitations;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        accounts.deleteAll();
        invitations.deleteAll();
        when(api.authorizeUrl(anyString()))
                .thenAnswer(inv -> "https://accounts.spotify.com/authorize?state=" + inv.getArgument(0));
    }

    @AfterEach
    void cleanUp() {
        invitations.deleteAll();
    }

    private void spotifyReturns(String code, String access, String refresh, String userId, String name) {
        when(api.exchangeCode(code)).thenReturn(new TokenResponse(access, "Bearer", SpotifyApi.SCOPES, 3600, refresh));
        when(api.me(access)).thenReturn(new Me(userId, name));
    }

    private MockHttpSession adminSession(String state) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SpotifyController.STATE_ATTR, state);
        return session;
    }

    // --- connecting yourself ---------------------------------------------------------------------------------

    @Test
    void notConnectedPageOffersConnect() throws Exception {
        mvc.perform(get("/spotify"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Noch kein Konto verbunden")))
                .andExpect(content().string(containsString("Mit Spotify verbinden")))
                .andExpect(content().string(containsString("Einladungslink erstellen")));
    }

    @Test
    void connectRedirectsToSpotifyAndRemembersState() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/spotify/connect").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("https://accounts.spotify.com/authorize?state=*"));
        assertThat(session.getAttribute(SpotifyController.STATE_ATTR)).isNotNull();
        assertThat(session.getAttribute(SpotifyController.INVITE_ATTR)).isNull();
    }

    @Test
    void callbackWithWrongStateIsRejected() throws Exception {
        mvc.perform(get("/spotify/callback").param("code", "c").param("state", "other").session(adminSession("expected")))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attributeExists("error"));

        verify(api, never()).exchangeCode(anyString());
        assertThat(accounts.findAll()).isEmpty();
    }

    @Test
    void callbackWithErrorFromSpotifyIsShown() throws Exception {
        mvc.perform(get("/spotify/callback").param("error", "access_denied").param("state", "s").session(adminSession("s")))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("error", containsString("access_denied")));
    }

    @Test
    void firstAccountBecomesDefaultAndTokensAreEncrypted() throws Exception {
        spotifyReturns("the-code", "acc-1", "ref-1", "chris123", "Chris");
        MockHttpSession session = adminSession("s1");

        mvc.perform(get("/spotify/callback").param("code", "the-code").param("state", "s1").session(session))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("success", containsString("Chris (Standardkonto)")));

        var account = accounts.findDefault().orElseThrow();
        assertThat(account.spotifyUserId()).isEqualTo("chris123");
        assertThat(account.refreshToken()).isEqualTo("ref-1");
        assertThat(account.accessTokenValid()).isTrue();
        assertThat(session.getAttribute(SpotifyController.STATE_ATTR)).isNull();

        String raw = jdbc.queryForObject("SELECT refresh_token FROM spotify_account WHERE id = ?", String.class,
                account.id());
        assertThat(raw).startsWith("v1:").doesNotContain("ref-1");

        mvc.perform(get("/spotify"))
                .andExpect(content().string(containsString("Chris")))
                .andExpect(content().string(containsString("Standard")))
                .andExpect(content().string(containsString("verschlüsselt gespeichert")));
    }

    @Test
    void secondAccountIsNotDefaultAndReconnectKeepsRow() throws Exception {
        long chris = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1",
                OffsetDateTime.now().plusMinutes(30));
        spotifyReturns("c2", "acc-2", "ref-2", "elena1", "Elena");

        mvc.perform(get("/spotify/callback").param("code", "c2").param("state", "s").session(adminSession("s")))
                .andExpect(flash().attribute("success", not(containsString("Standardkonto"))));
        assertThat(accounts.findAll()).hasSize(2);
        assertThat(accounts.findDefault().orElseThrow().id()).isEqualTo(chris);

        spotifyReturns("c3", "acc-3", "ref-3", "elena1", "Elena");
        mvc.perform(get("/spotify/callback").param("code", "c3").param("state", "t").session(adminSession("t")));
        assertThat(accounts.findAll()).hasSize(2);
        assertThat(accounts.findByUserId("elena1").orElseThrow().refreshToken()).isEqualTo("ref-3");
    }

    @Test
    void defaultAccountCanBeChanged() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1", OffsetDateTime.now().plusMinutes(30));
        long elena = accounts.save("elena1", "Elena", SpotifyApi.SCOPES, "ref-2", "acc-2",
                OffsetDateTime.now().plusMinutes(30));

        mvc.perform(post("/spotify/accounts/{id}/default", elena)).andExpect(redirectedUrl("/spotify"));

        assertThat(accounts.findDefault().orElseThrow().id()).isEqualTo(elena);
        assertThat(accounts.findAll().stream().filter(a -> a.isDefault()).count()).isEqualTo(1);
    }

    @Test
    void testPlaylistUsesTokenOfThatAccountWithoutRefresh() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1", OffsetDateTime.now().plusMinutes(30));
        long elena = accounts.save("elena1", "Elena", SpotifyApi.SCOPES, "ref-2", "acc-2",
                OffsetDateTime.now().plusMinutes(30));
        when(api.createPlaylist(eq("acc-2"), org.mockito.ArgumentMatchers.startsWith("chartlists Test"), anyString(), eq(false)))
                .thenReturn(new CreatedPlaylist("pl1", "chartlists Test",
                        Map.of("spotify", "https://open.spotify.com/playlist/pl1")));

        mvc.perform(post("/spotify/accounts/{id}/test-playlist", elena))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attributeExists("success"))
                .andExpect(flash().attribute("playlistUrl", "https://open.spotify.com/playlist/pl1"));

        verify(api, never()).refresh(anyString());
    }

    @Test
    void expiredAccessTokenIsRefreshedAndOldRefreshTokenKept() throws Exception {
        long id = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "old-acc",
                OffsetDateTime.now().minusMinutes(5));
        when(api.refresh("ref-1")).thenReturn(new TokenResponse("new-acc", "Bearer", SpotifyApi.SCOPES, 3600, null));
        when(api.createPlaylist(eq("new-acc"), anyString(), anyString(), eq(false)))
                .thenReturn(new CreatedPlaylist("pl2", "chartlists Test", Map.of()));

        mvc.perform(post("/spotify/accounts/{id}/test-playlist", id))
                .andExpect(flash().attributeExists("success"));

        var account = accounts.findById(id).orElseThrow();
        assertThat(account.accessToken()).isEqualTo("new-acc");
        assertThat(account.refreshToken()).isEqualTo("ref-1");
        assertThat(account.accessTokenValid()).isTrue();
    }

    @Test
    void disconnectDeletesAccount() throws Exception {
        long id = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1",
                OffsetDateTime.now().plusMinutes(30));

        mvc.perform(post("/spotify/accounts/{id}/disconnect", id))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("info", containsString("getrennt")));

        assertThat(accounts.findAll()).isEmpty();
    }

    @Test
    void defaultAccountCannotBeDisconnectedWhileOthersExist() throws Exception {
        long chris = accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1",
                OffsetDateTime.now().plusMinutes(30));
        accounts.save("elena1", "Elena", SpotifyApi.SCOPES, "ref-2", "acc-2", OffsetDateTime.now().plusMinutes(30));

        mvc.perform(post("/spotify/accounts/{id}/disconnect", chris))
                .andExpect(flash().attribute("error", containsString("Standardkonto")));
        assertThat(accounts.findAll()).hasSize(2);
    }

    // --- invitations -----------------------------------------------------------------------------------------

    private String createInvitation(String note) throws Exception {
        MvcResult r = mvc.perform(post("/spotify/invitations").param("note", note))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attribute("inviteLink", startsWith("https://playlists.example.com/invite/")))
                .andReturn();
        String link = (String) r.getFlashMap().get("inviteLink");
        return link.substring(link.lastIndexOf('/') + 1);
    }

    @Test
    void invitationLinkIsShownOnceAndOnlyItsHashStored() throws Exception {
        String token = createInvitation("Elena");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM SPOTIFY_INVITATION WHERE TOKEN_HASH = ?",
                Integer.class, token)).isZero();
        mvc.perform(get("/spotify"))
                .andExpect(content().string(containsString("Elena")))
                .andExpect(content().string(containsString("offen, gültig bis")))
                .andExpect(content().string(not(containsString(token))));
    }

    @Test
    void invitedPersonConnectsWithoutAppAccess() throws Exception {
        accounts.save("chris123", "Chris", SpotifyApi.SCOPES, "ref-1", "acc-1", OffsetDateTime.now().plusMinutes(30));
        String token = createInvitation("Elena R&B");

        // landing page: explains, nothing consumed
        mvc.perform(get("/invite/{t}", token))
                .andExpect(status().isOk())
                .andExpect(view().name("invite"))
                .andExpect(content().string(containsString("Continue to Spotify")))
                .andExpect(content().string(not(containsString("Queue"))));   // no app navigation

        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/invite/{t}/go", token).session(session))
                .andExpect(redirectedUrlPattern("https://accounts.spotify.com/authorize?state=*"));
        String state = (String) session.getAttribute(SpotifyController.STATE_ATTR);
        assertThat(session.getAttribute(SpotifyController.INVITE_ATTR)).isNotNull();

        spotifyReturns("ic", "acc-e", "ref-e", "elena1", "Elena");
        mvc.perform(get("/spotify/callback").param("code", "ic").param("state", state).session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("invite-result"))
                .andExpect(content().string(containsString("Connected – thank you!")))
                .andExpect(content().string(containsString("Elena")));

        var elena = accounts.findByUserId("elena1").orElseThrow();
        assertThat(elena.isDefault()).isFalse();
        assertThat(elena.note()).isEqualTo("Elena R&B");
        assertThat(invitations.findByToken(token).orElseThrow().used()).isTrue();
        assertThat(invitations.findByToken(token).orElseThrow().accountId()).isEqualTo(elena.id());

        // one-time: the link no longer works
        mvc.perform(get("/invite/{t}", token))
                .andExpect(view().name("invite-result"))
                .andExpect(content().string(containsString("Invitation not valid")));
    }

    @Test
    void declinedInvitationStoresNothingAndStaysValid() throws Exception {
        String token = createInvitation("Terry");
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/invite/{t}/go", token).session(session));
        String state = (String) session.getAttribute(SpotifyController.STATE_ATTR);

        mvc.perform(get("/spotify/callback").param("error", "access_denied").param("state", state).session(session))
                .andExpect(view().name("invite-result"))
                .andExpect(content().string(containsString("declined")));

        assertThat(accounts.findAll()).isEmpty();
        assertThat(invitations.findByToken(token).orElseThrow().valid()).isTrue();
    }

    @Test
    void expiredOrUnknownInvitationIsRefused() throws Exception {
        String token = createInvitation("Terry");
        jdbc.update("UPDATE SPOTIFY_INVITATION SET EXPIRES_AT = now() - INTERVAL '1 minute'");

        mvc.perform(get("/invite/{t}/go", token))
                .andExpect(view().name("invite-result"))
                .andExpect(content().string(containsString("Invitation not valid")));
        mvc.perform(get("/invite/{t}", "nonsense"))
                .andExpect(content().string(containsString("Invitation not valid")));
        verify(api, never()).authorizeUrl(anyString());
    }

    @Test
    void failedConnectKeepsInvitationValid() throws Exception {
        String token = createInvitation("Terry");
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/invite/{t}/go", token).session(session));
        String state = (String) session.getAttribute(SpotifyController.STATE_ATTR);
        when(api.exchangeCode("x")).thenThrow(new IllegalStateException("403 user not registered"));

        mvc.perform(get("/spotify/callback").param("code", "x").param("state", state).session(session))
                .andExpect(content().string(containsString("Connection failed")))
                .andExpect(content().string(not(containsString("403"))));   // no internals for guests

        assertThat(invitations.findByToken(token).orElseThrow().valid()).isTrue();
    }

    @Test
    void revokedInvitationNoLongerWorks() throws Exception {
        String token = createInvitation("Terry");
        long id = invitations.findByToken(token).orElseThrow().id();

        mvc.perform(post("/spotify/invitations/{id}/delete", id)).andExpect(redirectedUrl("/spotify"));

        mvc.perform(get("/invite/{t}", token))
                .andExpect(content().string(containsString("Invitation not valid")));
    }

}
