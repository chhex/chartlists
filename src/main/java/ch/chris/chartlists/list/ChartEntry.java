package ch.chris.chartlists.list;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Ein Eintrag einer ChartList, so wie die Quelle ihn geschrieben hat. Kernfelder fuer alle Quellen,
 * quellspezifische Werte in {@code extra} (siehe {@link ch.chris.chartlists.chart.ExtraField}).
 */
public record ChartEntry(
        long id,
        int listPosition,
        Integer currentRank,
        boolean tie,
        String previousPeriodRank,
        String artist,
        String songTitle,
        String label,
        String songwriters,
        Integer periodSpins,
        Map<String, Object> extra,
        Long searchBasisId,
        OffsetDateTime skippedAt) {

    public ChartEntry {
        extra = extra == null ? Map.of() : extra;
    }

    /** "Diese Woche nicht" - aus der Queue ausgeblendet. */
    public boolean skipped() {
        return skippedAt != null;
    }

    /** Anzeige wie auf der Quelle: "*26" bei Ties. */
    public String currentRankDisplay() {
        if (currentRank == null) {
            return "";
        }
        return (tie ? "*" : "") + currentRank;
    }

    /** Zusatzwert fuer die Anzeige, null wenn nicht vorhanden. */
    public Object extra(String key) {
        return extra.get(key);
    }

}
