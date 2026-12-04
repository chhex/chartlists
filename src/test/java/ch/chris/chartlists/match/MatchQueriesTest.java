package ch.chris.chartlists.match;

import ch.chris.chartlists.match.MatchRepository.SearchBasis;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class MatchQueriesTest {

    private static SearchBasis basis(String artist, String title) {
        return new SearchBasis(1, artist, title, LocalDate.of(2026, 11, 27));
    }

    @Test
    void standardSeries() {
        assertThat(MatchService.queries(basis("Ghost Band", "Nowhere Song"))).containsExactly(
                "track:\"Nowhere Song\" artist:\"Ghost Band\"",
                "track:\"Nowhere Song\"",
                "Nowhere Song Ghost Band");
    }

    @Test
    void andInArtistAddsAmpersandVariant() {
        assertThat(MatchService.queries(basis("Brad Kaylor And Mineral Bluff Revue", "Oh, Athena"))).containsExactly(
                "track:\"Oh, Athena\" artist:\"Brad Kaylor And Mineral Bluff Revue\"",
                "track:\"Oh, Athena\" artist:\"Brad Kaylor & Mineral Bluff Revue\"",
                "track:\"Oh, Athena\"",
                "Oh, Athena Brad Kaylor And Mineral Bluff Revue");
    }

    @Test
    void andInsideAWordIsNotReplaced() {
        assertThat(MatchService.queries(basis("Sandy Andrews", "X"))).hasSize(3);
    }

    @Test
    void quotesAreRemoved() {
        assertThat(MatchService.queries(basis("A", "Say \"Hello\"")).get(0))
                .isEqualTo("track:\"Say Hello\" artist:\"A\"");
    }
}
