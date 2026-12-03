package ch.chris.chartlists.spotify;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Reine HTTP-Aufrufe gegen Spotify (Accounts-Service und Web API), ohne Logik.
 * Endpunkte nach den Development-Mode-Regeln seit Feb 2026:
 * Playlist anlegen nur noch ueber POST /me/playlists.
 */
@Component
public class SpotifyApi {

    static final String ACCOUNTS = "https://accounts.spotify.com";
    static final String API = "https://api.spotify.com/v1";

    /** Nur was wir brauchen: Playlists lesen und schreiben. */
    public static final String SCOPES = "playlist-read-private playlist-modify-private playlist-modify-public";

    public record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("scope") String scope,
            @JsonProperty("expires_in") int expiresIn,
            @JsonProperty("refresh_token") String refreshToken) {
    }

    public record Me(String id, @JsonProperty("display_name") String displayName) {
    }

    public record CreatedPlaylist(String id, String name,
                                  @JsonProperty("external_urls") Map<String, String> externalUrls) {
        public String url() {
            return externalUrls != null ? externalUrls.get("spotify") : null;
        }
    }

    /** Fehler von Spotify mit Status und (gekuerzter) Antwort, fuer verstaendliche Meldungen. */
    public static class SpotifyApiException extends RuntimeException {
        public SpotifyApiException(String what, RestClientResponseException e) {
            super(what + " fehlgeschlagen: HTTP " + e.getStatusCode().value() + " "
                    + abbreviate(e.getResponseBodyAsString()), e);
        }

        private static String abbreviate(String s) {
            return s == null ? "" : (s.length() > 300 ? s.substring(0, 300) + "…" : s);
        }
    }

    private final SpotifyProperties props;
    private final RestClient accounts;
    private final RestClient api;

    public SpotifyApi(SpotifyProperties props, RestClient.Builder builder) {
        this.props = props;
        this.accounts = builder.clone().baseUrl(ACCOUNTS).build();
        this.api = builder.clone().baseUrl(API).build();
    }

    public String authorizeUrl(String state) {
        return UriComponentsBuilder.fromUriString(ACCOUNTS + "/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", props.clientId())
                .queryParam("scope", SCOPES)
                .queryParam("redirect_uri", props.redirectUri())
                .queryParam("state", state)
                .encode()
                .build()
                .toUriString();
    }

    public TokenResponse exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", props.redirectUri());
        return tokenRequest(form, "Token-Tausch");
    }

    public TokenResponse refresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return tokenRequest(form, "Token-Refresh");
    }

    public Me me(String accessToken) {
        try {
            return api.get().uri("/me")
                    .headers(h -> h.setBearerAuth(accessToken))
                    .retrieve()
                    .body(Me.class);
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Profil laden (/me)", e);
        }
    }

    public CreatedPlaylist createPlaylist(String accessToken, String name, String description, boolean isPublic) {
        try {
            return api.post().uri("/me/playlists")
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("name", name, "description", description, "public", isPublic))
                    .retrieve()
                    .body(CreatedPlaylist.class);
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist anlegen", e);
        }
    }

    private TokenResponse tokenRequest(MultiValueMap<String, String> form, String what) {
        String basic = Base64.getEncoder().encodeToString(
                (props.clientId() + ":" + props.clientSecret()).getBytes(StandardCharsets.UTF_8));
        try {
            return accounts.post().uri("/api/token")
                    .header(HttpHeaders.AUTHORIZATION, "Basic " + basic)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(TokenResponse.class);
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException(what, e);
        }
    }

}
