package ch.chris.chartlists.spotify;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SpotifyLinksTest {

    private static final String ID = "4uLU6hMCjMI75M1A2tKUQC";

    @ParameterizedTest
    @ValueSource(strings = {
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc123",
            "  https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC?si=x  ",
            "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
            "4uLU6hMCjMI75M1A2tKUQC"})
    void recognizesTrackLinks(String input) {
        assertThat(SpotifyLinks.trackId(input)).contains(ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC",
            "https://evil.example/track/4uLU6hMCjMI75M1A2tKUQC",
            "spotify:track:short",
            "City of Angels"})
    void rejectsEverythingElse(String input) {
        assertThat(SpotifyLinks.trackId(input)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://open.spotify.com/playlist/4uLU6hMCjMI75M1A2tKUQC?si=abc",
            "https://open.spotify.com/intl-de/playlist/4uLU6hMCjMI75M1A2tKUQC",
            "spotify:playlist:4uLU6hMCjMI75M1A2tKUQC",
            "4uLU6hMCjMI75M1A2tKUQC"})
    void recognizesPlaylistLinks(String input) {
        assertThat(SpotifyLinks.playlistId(input)).contains(ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "https://evil.example/playlist/4uLU6hMCjMI75M1A2tKUQC",
            "spotify:playlist:short"})
    void rejectsNonPlaylistLinks(String input) {
        assertThat(SpotifyLinks.playlistId(input)).isEmpty();
    }
}
