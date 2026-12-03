package ch.chris.chartlists.spotify;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Das verbundene Spotify-Konto. Tokens werden nie im UI angezeigt. */
public record SpotifyAccount(
        String spotifyUserId,
        String displayName,
        String scopes,
        String refreshToken,
        String accessToken,
        OffsetDateTime accessExpiresAt,
        OffsetDateTime connectedAt) {

    /** Spotify laesst Refresh-Tokens 6 Monate nach der Autorisierung ablaufen. */
    public static final int REFRESH_TOKEN_MONTHS = 6;

    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Access-Token noch mindestens 60 s gueltig? */
    public boolean accessTokenValid() {
        return accessToken != null && accessExpiresAt != null
                && accessExpiresAt.isAfter(OffsetDateTime.now().plusSeconds(60));
    }

    public OffsetDateTime reconnectBy() {
        return connectedAt.plusMonths(REFRESH_TOKEN_MONTHS);
    }

    /** Weniger als 14 Tage bis zum noetigen Neu-Verbinden. */
    public boolean reconnectSoon() {
        return reconnectBy().isBefore(OffsetDateTime.now().plusDays(14));
    }

    public String connectedAtDisplay() {
        return DATE_TIME.format(connectedAt.atZoneSameInstant(ZURICH));
    }

    public String reconnectByDisplay() {
        return DATE.format(reconnectBy().atZoneSameInstant(ZURICH));
    }

    public String accessExpiresAtDisplay() {
        return accessExpiresAt == null ? "–" : DATE_TIME.format(accessExpiresAt.atZoneSameInstant(ZURICH));
    }

    public String displayNameOrId() {
        return displayName != null && !displayName.isBlank() ? displayName : spotifyUserId;
    }

}
