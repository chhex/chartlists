package ch.chris.chartlists.spotify;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Liest die Track-ID aus dem, was man in Spotify mit "Link kopieren" bekommt. */
public final class SpotifyLinks {

    private static final Pattern URL = Pattern.compile(
            "^https?://open\\.spotify\\.com/(?:intl-[a-z]{2}(?:-[a-z]{2})?/)?track/([A-Za-z0-9]{22})(?:[/?#].*)?$");
    private static final Pattern URI = Pattern.compile("^spotify:track:([A-Za-z0-9]{22})$");
    private static final Pattern ID = Pattern.compile("^([A-Za-z0-9]{22})$");

    private SpotifyLinks() {
    }

    /**
     * Akzeptiert {@code https://open.spotify.com/track/<id>?si=...} (auch mit intl-de/),
     * {@code spotify:track:<id>} oder die nackte 22-stellige ID.
     */
    public static Optional<String> trackId(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String s = input.trim();
        for (Pattern p : new Pattern[]{URL, URI, ID}) {
            Matcher m = p.matcher(s);
            if (m.matches()) {
                return Optional.of(m.group(1));
            }
        }
        return Optional.empty();
    }
}
