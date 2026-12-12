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
import java.util.List;
import java.util.Map;

/**
 * Reine HTTP-Aufrufe gegen Spotify (Accounts-Service und Web API), ohne Logik.
 * Endpunkte nach den Development-Mode-Regeln seit Feb 2026:
 * Playlist anlegen nur noch ueber POST /me/playlists, Inhalt ueber /playlists/{id}/items (nicht mehr /tracks).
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

    /** Just enough of a playlist to check who owns it. */
    public record PlaylistInfo(String id, String name, Owner owner) {
        public String ownerId() {
            return owner == null ? null : owner.id();
        }
    }

    public record Owner(String id, @JsonProperty("display_name") String displayName) {
    }

    /** Ein Track aus der Suche, auf das Noetige reduziert. */
    public record Track(String id, String name, List<String> artists, String album, String releaseDate, String isrc) {
    }

    // Rohstruktur der Such-Antwort: {"tracks":{"items":[...]}}
    record SearchResponse(SearchTracks tracks) {
    }

    record SearchTracks(List<RawTrack> items) {
    }

    record RawTrack(String id, String name, List<RawArtist> artists, RawAlbum album,
                    @JsonProperty("external_ids") Map<String, String> externalIds) {
    }

    record RawArtist(String name) {
    }

    record RawAlbum(String name, @JsonProperty("release_date") String releaseDate) {
    }

    /** Fehler von Spotify mit Status und (gekuerzter) Antwort, fuer verstaendliche Meldungen. */
    public static class SpotifyApiException extends RuntimeException {
        private final int status;

        public SpotifyApiException(String what, RestClientResponseException e) {
            super(what + " fehlgeschlagen: HTTP " + e.getStatusCode().value() + " "
                    + abbreviate(e.getResponseBodyAsString()), e);
            this.status = e.getStatusCode().value();
        }

        /** HTTP-Status, z.B. 429 = Rate-Limit. */
        public int status() {
            return status;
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
                // always show the consent page, so a browser logged in as someone else can switch account
                .queryParam("show_dialog", "true")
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

    /** Track-Suche; seit Feb 2026 maximal 10 Treffer pro Anfrage. Markt = Land des Kontos. */
    public List<Track> searchTracks(String accessToken, String query, int limit) {
        try {
            SearchResponse r = api.get()
                    .uri(u -> u.path("/search")
                            .queryParam("q", query)
                            .queryParam("type", "track")
                            .queryParam("limit", Math.min(limit, 10))
                            // kein market-Parameter: mit Benutzer-Token gilt automatisch das Land
                            // des Kontos. "from_token" ist seit Nov 2024 veraltet und fuehrt zu
                            // 403 "Insufficient client scope".
                            .build())
                    .headers(h -> h.setBearerAuth(accessToken))
                    .retrieve()
                    .body(SearchResponse.class);
            if (r == null || r.tracks() == null || r.tracks().items() == null) {
                return List.of();
            }
            return r.tracks().items().stream()
                    .filter(t -> t != null && t.id() != null)
                    .map(t -> new Track(
                            t.id(),
                            t.name(),
                            t.artists() == null ? List.of() : t.artists().stream().map(RawArtist::name).toList(),
                            t.album() == null ? null : t.album().name(),
                            t.album() == null ? null : t.album().releaseDate(),
                            t.externalIds() == null ? null : t.externalIds().get("isrc")))
                    .toList();
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Suche", e);
        }
    }

    public CreatedPlaylist createPlaylist(String accessToken, String name, String description, boolean isPublic) {
        try {
            return api.post().uri("/me/playlists")
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("name", name, "description", description))
                    .retrieve()
                    .body(CreatedPlaylist.class);
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist anlegen", e);
        }
    }

    /** Inhalt einer Playlist komplett ersetzen (max. 100 Tracks; Charts haben hoechstens 50). */
    public void replacePlaylistItems(String accessToken, String playlistId, List<String> trackIds) {
        if (trackIds.size() > 100) {
            throw new IllegalArgumentException("Hoechstens 100 Tracks pro Aufruf, waren " + trackIds.size());
        }
        try {
            api.put().uri("/playlists/{id}/items", playlistId)
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("uris", trackIds.stream().map(id -> "spotify:track:" + id).toList()))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist-Inhalt ersetzen", e);
        }
    }

    /**
     * Name und Beschreibung einer bestehenden Playlist aendern. Die Sichtbarkeit bleibt bewusst unangetastet:
     * sie wird nur beim Anlegen gesetzt und danach in Spotify verwaltet.
     */
    public void updatePlaylistDetails(String accessToken, String playlistId, String name, String description) {
        try {
            api.put().uri("/playlists/{id}", playlistId)
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("name", name, "description", description))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist-Details ändern", e);
        }
    }

    /** GET /playlists/{id}, reduced to id, name and owner. */
    public PlaylistInfo playlist(String accessToken, String playlistId) {
        try {
            return api.get().uri(u -> u.path("/playlists/{id}").queryParam("fields", "id,name,owner(id,display_name)")
                            .build(playlistId))
                    .headers(h -> h.setBearerAuth(accessToken))
                    .retrieve()
                    .body(PlaylistInfo.class);
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist laden", e);
        }
    }

    /**
     * Removes a playlist from the current user's library. For one's own playlist this is what Spotify calls
     * "delete" (there is no real delete). Since Feb 2026 via DELETE /me/library (scope playlist-modify-public).
     */
    public void removePlaylistFromLibrary(String accessToken, String playlistId) {
        try {
            api.delete().uri(u -> u.path("/me/library").queryParam("uris", "spotify:playlist:" + playlistId).build())
                    .headers(h -> h.setBearerAuth(accessToken))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new SpotifyApiException("Playlist entfernen", e);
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
