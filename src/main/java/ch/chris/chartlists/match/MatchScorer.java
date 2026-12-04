package ch.chris.chartlists.match;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Bewertet einen Such-Treffer gegen die Suchbasis: 0.0 (passt nicht) bis 1.0 (passt genau).
 * <ul>
 *   <li>60 % Titel-Aehnlichkeit, 40 % Artist-Aehnlichkeit (bester der Track-Artists)</li>
 *   <li>Jahr: Chart-Songs sind hoechstens ~18 Monate alt. Deutlich aeltere Aufnahme → Abzug
 *       (meist anderes Original), passendes Jahr → kleiner Bonus</li>
 *   <li>Live/Karaoke/Instrumental/Remix/Demo → Abzug, sofern nicht im gesuchten Titel</li>
 * </ul>
 * Bewusst einfach und nachvollziehbar - die Schwellen werden an echten Daten kalibriert.
 */
public final class MatchScorer {

    static final double TITLE_WEIGHT = 0.6;
    static final double ARTIST_WEIGHT = 0.4;
    static final double YEAR_BONUS = 0.05;
    static final double OLD_RECORDING_PENALTY = 0.15;
    static final double VERSION_PENALTY = 0.25;

    private static final Pattern VERSION = Pattern.compile(
            "\\b(live|karaoke|instrumental|remix|demo)\\b", Pattern.CASE_INSENSITIVE);
    /** " - Remastered 2020", " - Single Version" usw. am Titelende */
    private static final Pattern DASH_SUFFIX = Pattern.compile("\\s+-\\s+.*$");

    private MatchScorer() {
    }

    public static double score(String searchArtist, String searchTitle, LocalDate firstSeen,
                               String trackName, List<String> trackArtists, String releaseDate) {
        double title = similarity(Normalizer.key(searchTitle), Normalizer.key(cleanTrackTitle(trackName)));
        double artist = artistSimilarity(searchArtist, trackArtists);
        double score = TITLE_WEIGHT * title + ARTIST_WEIGHT * artist;

        Integer year = year(releaseDate);
        if (year != null && firstSeen != null) {
            int chartYear = firstSeen.getYear();
            if (chartYear - year > 3) {
                score -= OLD_RECORDING_PENALTY;
            } else if (chartYear - year >= -1) {
                score += YEAR_BONUS;
            }
        }

        if (trackName != null && VERSION.matcher(trackName).find() && !VERSION.matcher(searchTitle).find()) {
            score -= VERSION_PENALTY;
        }
        return round(Math.max(0, Math.min(1, score)));
    }

    /** Track-Titel ohne Featuring-Zusatz und ohne " - Remastered"-Suffix. */
    static String cleanTrackTitle(String name) {
        if (name == null) {
            return "";
        }
        return Normalizer.searchTitle(DASH_SUFFIX.matcher(name).replaceAll(""));
    }

    static double artistSimilarity(String searchArtist, List<String> trackArtists) {
        if (trackArtists == null || trackArtists.isEmpty()) {
            return 0;
        }
        String wanted = Normalizer.keyArtist(searchArtist);
        double best = 0;
        for (String a : trackArtists) {
            best = Math.max(best, similarity(wanted, Normalizer.keyArtist(a)));
        }
        // "Kenny & Amanda Smith" kann bei Spotify als zwei Artists gefuehrt sein
        String joined = Normalizer.key(String.join(" and ", trackArtists));
        return Math.max(best, similarity(wanted, joined));
    }

    /**
     * 1.0 bei Gleichheit; sonst normierte Levenshtein-Aehnlichkeit. Ist der eine Text im andern
     * enthalten (z.B. "typhoon" in "typhoon dudley connell"), mindestens 0.9.
     */
    static double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        if (a.equals(b)) {
            return 1;
        }
        int max = Math.max(a.length(), b.length());
        double ratio = 1.0 - (double) levenshtein(a, b) / max;
        String shorter = a.length() <= b.length() ? a : b;
        String longer = shorter == a ? b : a;
        if (shorter.length() >= 4 && (" " + longer + " ").contains(" " + shorter + " ")) {
            ratio = Math.max(ratio, 0.9);
        }
        return ratio;
    }

    static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = curr;
            curr = t;
        }
        return prev[b.length()];
    }

    static Integer year(String releaseDate) {
        if (releaseDate == null || releaseDate.length() < 4) {
            return null;
        }
        try {
            return Integer.valueOf(releaseDate.substring(0, 4));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

}
