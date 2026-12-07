package ch.chris.chartlists.match;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Faelle aus der Kalibrierungs-Vorbereitung; Schwellen: sicher >= 0.90, unsicher >= 0.60. */
class MatchScorerTest {

    private static final LocalDate CHART = LocalDate.of(2026, 11, 27);

    private static double score(String artist, String title, String name, List<String> artists, String date) {
        return MatchScorer.score(artist, title, CHART, name, artists, date);
    }

    @Test
    void exactMatchIsSure() {
        assertThat(score("Authentic Unlimited", "City Of Angels", "City of Angels",
                List.of("Authentic Unlimited"), "2026-06-12")).isEqualTo(1.0);
    }

    @Test
    void featuringAndVersionSuffixAreIgnored() {
        assertThat(score("Tim Stafford", "Typhoon", "Typhoon (feat. Dudley Connell)",
                List.of("Tim Stafford", "Dudley Connell"), "2026")).isGreaterThanOrEqualTo(0.9);
        assertThat(score("Balsam Range", "Simple Man", "Simple Man - Single Version",
                List.of("Balsam Range"), "2026-03")).isGreaterThanOrEqualTo(0.9);
    }

    @Test
    void liveInChartTitleMeansNoLivePenalty() {
        // RMR: "Whiskey Drinking Man (Live)" - die Live-Version ist gemeint
        assertThat(score("Dan Tyminski", Normalizer.searchTitle("Whiskey Drinking Man (Live)"),
                "Whiskey Drinking Man - Live", List.of("Dan Tyminski"), "2026")).isGreaterThanOrEqualTo(0.9);
        // ohne "Live" im Chart-Titel wird die Live-Version abgewertet
        assertThat(score("Dan Tyminski", "Whiskey Drinking Man",
                "Whiskey Drinking Man - Live", List.of("Dan Tyminski"), "2026")).isLessThan(0.9);
    }

    @Test
    void duoListedAsTwoArtistsIsSure() {
        assertThat(score("Kenny & Amanda Smith", "The Whole World Round", "The Whole World Round",
                List.of("Kenny Smith", "Amanda Smith"), "2026")).isGreaterThanOrEqualTo(0.9);
    }

    @Test
    void doubtfulCasesAreUncertain() {
        double live = score("Rhonda Vincent", "Far Away From Home", "Far Away From Home (Live)",
                List.of("Rhonda Vincent"), "2026");
        double wrongArtist = score("Donna Hughes", "Give Me A Trail", "Give Me A Trail",
                List.of("Someone Else"), "2026");
        double oldRecording = score("High Fidelity", "The Lonesome Road", "The Lonesome Road",
                List.of("High Fidelity"), "2019");
        assertThat(live).isBetween(0.6, 0.9);
        assertThat(wrongArtist).isBetween(0.6, 0.9);
        assertThat(oldRecording).isBetween(0.6, 0.9);
    }

    @Test
    void originalOfACoverIsNotAMatch() {
        assertThat(score("Balsam Range", "Simple Man", "Simple Man",
                List.of("Lynyrd Skynyrd"), "1973")).isLessThan(0.6);
    }

    @Test
    void similarityBasics() {
        assertThat(MatchScorer.similarity("abc", "abc")).isEqualTo(1.0);
        assertThat(MatchScorer.similarity("typhoon", "typhoon dudley connell")).isGreaterThanOrEqualTo(0.9);
        assertThat(MatchScorer.levenshtein("kitten", "sitting")).isEqualTo(3);
    }

}
