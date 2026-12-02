package ch.chris.chartlists.source;

import java.time.LocalDate;
import java.util.List;

/** Ergebnis eines Parser-Laufs: Chart-Datum laut Quelle und die Eintraege in Listenreihenfolge. */
public record ParsedChart(LocalDate chartDate, List<ParsedEntry> entries) {

    /**
     * Ein Chart-Eintrag. Felder, die in der Quelle leer sein koennen, sind nullable.
     *
     * @param position Reihenfolge in der Liste (1..n), auch bei Ties eindeutig
     * @param rankTw   Rang diese Woche; bei Ties haben mehrere Eintraege denselben Rang
     * @param rankLw   Rang letzte Woche, roh (Zahl, "*Zahl", "D", "R" oder null)
     * @param rank2w   Rang vor zwei Wochen, roh
     */
    public record ParsedEntry(
            int position,
            Integer rankTw,
            boolean tie,
            String rankLw,
            String rank2w,
            String artist,
            String title,
            String label,
            String songwriters,
            Integer spinsTw,
            Integer spinsLw,
            Integer spins2w,
            Integer spinsTotal) {
    }

}
