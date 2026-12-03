package ch.chris.chartlists.spotify;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Zugangsdaten der Spotify-App (developer.spotify.com), aus der .env. */
@ConfigurationProperties(prefix = "app.spotify")
public record SpotifyProperties(String clientId, String clientSecret, String redirectUri) {

    public boolean configured() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }

}
