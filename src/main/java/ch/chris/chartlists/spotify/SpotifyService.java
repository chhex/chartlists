package ch.chris.chartlists.spotify;

import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyApi.Me;
import ch.chris.chartlists.spotify.SpotifyApi.TokenResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Connected accounts: connect (OAuth authorization code flow), provide a valid access token per account
 * (refresh when needed), default account, disconnect.
 */
@Service
public class SpotifyService {

    private static final Logger log = LoggerFactory.getLogger(SpotifyService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Zurich"));

    private final SpotifyProperties props;
    private final SpotifyApi api;
    private final SpotifyAccountRepository accounts;
    private final TokenCipher cipher;

    public SpotifyService(SpotifyProperties props, SpotifyApi api, SpotifyAccountRepository accounts,
                          TokenCipher cipher) {
        this.props = props;
        this.api = api;
        this.accounts = accounts;
        this.cipher = cipher;
    }

    public boolean configured() {
        return props.configured();
    }

    public String redirectUri() {
        return props.redirectUri();
    }

    /** Public base URL of the app, derived from the redirect URI (…/spotify/callback). */
    public String baseUrl() {
        String r = props.redirectUri() == null ? "" : props.redirectUri();
        return r.replaceFirst("/spotify/callback/?$", "");
    }

    /** Tokens encrypted at rest? (key set and no plaintext left) */
    public boolean tokensEncrypted() {
        return cipher.enabled() && !accounts.anyPlaintextTokens();
    }

    public boolean encryptionKeySet() {
        return cipher.enabled();
    }

    /** The default account (matching, new playlists). */
    public Optional<SpotifyAccount> account() {
        return accounts.findDefault();
    }

    public Optional<SpotifyAccount> account(long id) {
        return accounts.findById(id);
    }

    public List<SpotifyAccount> accounts() {
        return accounts.findAll();
    }

    /** Random value: OAuth state (CSRF) and invitation tokens. */
    public static String newState() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String authorizeUrl(String state) {
        requireConfigured();
        return api.authorizeUrl(state);
    }

    /** Callback: exchange code for tokens, load profile, store account. */
    public SpotifyAccount connect(String code) {
        return connect(code, null);
    }

    /** Same, with a note (from an invitation). Reconnecting an existing Spotify user updates that account. */
    public SpotifyAccount connect(String code, String note) {
        requireConfigured();
        TokenResponse t = api.exchangeCode(code);
        if (t.refreshToken() == null) {
            throw new IllegalStateException("Spotify did not return a refresh token");
        }
        Me me = api.me(t.accessToken());
        long id = accounts.save(me.id(), me.displayName(), t.scope(), t.refreshToken(), t.accessToken(),
                expiresAt(t), note);
        log.info("Spotify connected: {} ({}), account {}", me.displayName(), me.id(), id);
        return accounts.findById(id).orElseThrow();
    }

    /** Valid access token of the default account. */
    public String accessToken() {
        SpotifyAccount account = accounts.findDefault()
                .orElseThrow(() -> new IllegalStateException("No Spotify account connected"));
        return accessToken(account);
    }

    /** Valid access token of a specific account; refreshed when needed. For scheduler and UI alike. */
    public String accessToken(long accountId) {
        SpotifyAccount account = accounts.findById(accountId)
                .orElseThrow(() -> new IllegalStateException("Spotify account " + accountId + " does not exist (any more)"));
        return accessToken(account);
    }

    private String accessToken(SpotifyAccount account) {
        if (account.accessTokenValid()) {
            return account.accessToken();
        }
        requireConfigured();
        TokenResponse t = api.refresh(account.refreshToken());
        accounts.updateTokens(account.id(), t.accessToken(), expiresAt(t), t.refreshToken());
        log.info("Spotify access token of {} refreshed (valid until {})", account.displayNameOrId(), expiresAt(t));
        return t.accessToken();
    }

    /** Empty private playlist as proof that the whole way to the API works for this account. */
    public CreatedPlaylist createTestPlaylist(long accountId) {
        String token = accessToken(accountId);
        String name = "chartlists Test " + STAMP.format(OffsetDateTime.now());
        return api.createPlaylist(token, name,
                "Test playlist from chartlists – can be deleted", false);
    }

    public void setDefault(long accountId) {
        accounts.findById(accountId).orElseThrow(() -> new IllegalStateException("Account does not exist (any more)"));
        accounts.setDefault(accountId);
    }

    /**
     * Disconnect = delete tokens. Refused while the account owns playlists (they would become unwritable)
     * and for the default account while others exist (matching needs one).
     */
    public SpotifyAccount disconnect(long accountId) {
        SpotifyAccount a = accounts.findById(accountId)
                .orElseThrow(() -> new IllegalStateException("Account does not exist (any more)"));
        int owned = accounts.playlistCount(accountId);
        if (owned > 0) {
            throw new IllegalStateException(a.displayNameOrId() + " still owns " + owned
                    + " playlist(s) – assign them to another account first.");
        }
        if (a.isDefault() && accounts.findAll().size() > 1) {
            throw new IllegalStateException("The default account can only be disconnected once another account is the default.");
        }
        accounts.delete(accountId);
        log.info("Spotify account {} disconnected", a.displayNameOrId());
        return a;
    }

    private static OffsetDateTime expiresAt(TokenResponse t) {
        return OffsetDateTime.now().plusSeconds(t.expiresIn());
    }

    private void requireConfigured() {
        if (!props.configured()) {
            throw new IllegalStateException(
                    "Spotify not configured: SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET missing in the .env");
        }
    }

}
