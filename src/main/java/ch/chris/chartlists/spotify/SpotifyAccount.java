package ch.chris.chartlists.spotify;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * A connected Spotify account. Tokens are decrypted here and never shown in the UI.
 * The default account is used for matching and for playlists that have no owner yet.
 */
public record SpotifyAccount(
        long id,
        String spotifyUserId,
        String displayName,
        String scopes,
        String refreshToken,
        String accessToken,
        OffsetDateTime accessExpiresAt,
        OffsetDateTime connectedAt,
        boolean isDefault,
        String note) {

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

    /** "Chris" or "Elena (Elena R&B)" when the note adds something. */
    public String label() {
        String name = displayNameOrId();
        return note == null || note.isBlank() || note.equalsIgnoreCase(name) ? name : name + " (" + note + ")";
    }

}
