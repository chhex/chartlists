package ch.chris.chartlists.chart;

/**
 * Eine Chart-Reihe einer Site, z.B. "Bluegrass Today Weekly".
 * Jede Veroeffentlichung daraus ist eine ChartList (datiert).
 *
 * @param genres Genres kommasepariert, z.B. "Bluegrass, Americana" (nur Anzeige)
 */
public record Chart(
        long id,
        String code,
        String name,
        String url,
        String parser,
        int minEntries,
        String periodicity,
        long siteId,
        String siteName,
        String genres) {
}
