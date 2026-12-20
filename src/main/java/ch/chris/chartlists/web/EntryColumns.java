package ch.chris.chartlists.web;

import ch.chris.chartlists.chart.ExtraField;
import ch.chris.chartlists.list.ChartEntry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Welche Spalten die Listen-Ansicht zeigt: nur solche, die in dieser Liste Werte haben.
 * Spaltentitel der Raenge richten sich nach der Periode der Chart (TW/LW, TM/LM).
 */
public record EntryColumns(
        String currentHeader,
        String previousHeader,
        boolean showPrevious,
        boolean showSpins,
        List<Column> rankExtras,
        List<Column> spinExtras) {

    public record Column(String key, String header, String title, boolean muted) {
        public String css() {
            return muted ? "num muted" : "num";
        }
    }

    public static EntryColumns of(List<ChartEntry> entries, String periodicity) {
        boolean monthly = "MONTHLY".equals(periodicity);
        boolean weekly = periodicity == null || "WEEKLY".equals(periodicity);
        boolean yearly = "YEARLY".equals(periodicity) || "ONE_OFF".equals(periodicity);
        String current = weekly ? "TW" : monthly ? "TM" : yearly ? "Rank" : "#";
        String previous = weekly ? "LW" : monthly ? "LM" : "Previous";

        Set<String> keys = new LinkedHashSet<>();
        entries.forEach(e -> keys.addAll(e.extra().keySet()));

        List<Column> ranks = new ArrayList<>();
        List<Column> spins = new ArrayList<>();
        for (ExtraField f : ExtraField.values()) {           // feste Reihenfolge fuer bekannte Felder
            if (keys.remove(f.key())) {
                Column c = new Column(f.key(), f.header(), f.title(), f.muted());
                (f.placement() == ExtraField.Placement.RANKS ? ranks : spins).add(c);
            }
        }
        for (String unknown : keys) {                         // Unbekanntes generisch hinten anhaengen
            spins.add(new Column(unknown, unknown, unknown, true));
        }

        return new EntryColumns(current, previous,
                entries.stream().anyMatch(e -> e.previousPeriodRank() != null),
                entries.stream().anyMatch(e -> e.periodSpins() != null),
                List.copyOf(ranks), List.copyOf(spins));
    }
}
