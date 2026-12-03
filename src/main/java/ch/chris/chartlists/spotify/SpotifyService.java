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
import java.util.Optional;

/**
 * Logik rund um das verbundene Konto: Verbinden (OAuth Authorization Code Flow),
 * gueltigen Access-Token liefern (bei Bedarf per Refresh-Token erneuern), Trennen.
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

    public SpotifyService(SpotifyProperties props, SpotifyApi api, SpotifyAccountRepository accounts) {
        this.props = props;
        this.api = api;
        this.accounts = accounts;
    }

    public boolean configured() {
        return props.configured();
    }

    public String redirectUri() {
        return props.redirectUri();
    }

    public Optional<SpotifyAccount> account() {
        return accounts.find();
    }

    /** Zufaelliger state-Wert gegen CSRF; wird in der Session gemerkt und im Callback verglichen. */
    public static String newState() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String authorizeUrl(String state) {
        requireConfigured();
        return api.authorizeUrl(state);
    }

    /** Callback: Code gegen Tokens tauschen, Profil laden, Konto speichern. */
    public SpotifyAccount connect(String code) {
        requireConfigured();
        TokenResponse t = api.exchangeCode(code);
        if (t.refreshToken() == null) {
            throw new IllegalStateException("Spotify hat keinen Refresh-Token geliefert");
        }
        Me me = api.me(t.accessToken());
        accounts.save(me.id(), me.displayName(), t.scope(), t.refreshToken(), t.accessToken(), expiresAt(t));
        log.info("Spotify verbunden: {} ({})", me.displayName(), me.id());
        return accounts.find().orElseThrow();
    }

    /** Gueltiger Access-Token; erneuert ihn bei Bedarf. Fuer Scheduler und UI gleichermassen. */
    public String accessToken() {
        SpotifyAccount account = accounts.find()
                .orElseThrow(() -> new IllegalStateException("Kein Spotify-Konto verbunden"));
        if (account.accessTokenValid()) {
            return account.accessToken();
        }
        requireConfigured();
        TokenResponse t = api.refresh(account.refreshToken());
        accounts.updateTokens(t.accessToken(), expiresAt(t), t.refreshToken());
        log.info("Spotify Access-Token erneuert (gueltig bis {})", expiresAt(t));
        return t.accessToken();
    }

    /** Leere private Playlist als Beweis, dass der ganze Weg bis zur API funktioniert. */
    public CreatedPlaylist createTestPlaylist() {
        String token = accessToken();
        String name = "chartlists Test " + STAMP.format(OffsetDateTime.now());
        return api.createPlaylist(token, name,
                "Testplaylist von playlists.comprarli.com – kann gelöscht werden", false);
    }

    public void disconnect() {
        accounts.delete();
        log.info("Spotify-Konto getrennt");
    }

    private static OffsetDateTime expiresAt(TokenResponse t) {
        return OffsetDateTime.now().plusSeconds(t.expiresIn());
    }

    private void requireConfigured() {
        if (!props.configured()) {
            throw new IllegalStateException(
                    "Spotify nicht konfiguriert: SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET fehlen in der .env");
        }
    }

}
