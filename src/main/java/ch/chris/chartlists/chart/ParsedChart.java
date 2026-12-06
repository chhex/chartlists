package ch.chris.chartlists.chart;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Ergebnis eines Parser-Laufs: Chart-Datum laut Quelle und die Eintraege in Listenreihenfolge. */
public record ParsedChart(LocalDate chartDate, List<ParsedEntry> entries) {

    /**
     * Ein Chart-Eintrag. Kernfelder sind fuer alle Quellen gleich; was nur eine Quelle kennt, steht in
     * {@code extra} (Schluessel siehe {@link ExtraField}). Felder, die leer sein koennen, sind nullable.
     *
     * @param position           Reihenfolge in der Liste (1..n), auch bei Ties eindeutig
     * @param currentRank        Rang dieser Periode; bei Ties haben mehrere Eintraege denselben Rang
     * @param previousPeriodRank Rang der Vorperiode (Vorwoche/Vormonat), roh: Zahl, "*Zahl", "D", "R" oder null
     * @param periodSpins        Spins dieser Periode
     * @param extra              quellspezifische Werte (String oder Integer), nie null
     */
    public record ParsedEntry(
            int position,
            Integer currentRank,
            boolean tie,
            String previousPeriodRank,
            String artist,
            String songTitle,
            String label,
            String songwriters,
            Integer periodSpins,
            Map<String, Object> extra) {

        public ParsedEntry {
            extra = extra == null ? Map.of() : Map.copyOf(withoutNulls(extra));
        }

        private static Map<String, Object> withoutNulls(Map<String, Object> m) {
            java.util.LinkedHashMap<String, Object> copy = new java.util.LinkedHashMap<>();
            m.forEach((k, v) -> {
                if (v != null) {
                    copy.put(k, v);
                }
            });
            return copy;
        }

        /** Nur Kernfelder, ohne Zusatzwerte. */
        public static ParsedEntry of(int position, Integer currentRank, String artist, String songTitle) {
            return new ParsedEntry(position, currentRank, false, null, artist, songTitle, null, null, null, Map.of());
        }
    }

}
