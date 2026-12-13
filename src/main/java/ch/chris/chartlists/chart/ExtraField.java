package ch.chris.chartlists.chart;

import java.util.Arrays;
import java.util.Optional;

/**
 * Bekannte quellspezifische Felder in {@code CHART_ENTRY.EXTRA}: Schluessel, Spaltentitel und wo die Spalte
 * in der Listen-Ansicht steht. Unbekannte Schluessel werden generisch am Ende angezeigt.
 */
public enum ExtraField {

    // Bluegrass Today
    TWO_WEEKS_AGO_RANK("twoWeeksAgoRank", "2W", "Rang vor 2 Wochen", Placement.RANKS, true),
    SPINS_LW("spinsLw", "LW", "Spins Vorperiode", Placement.SPINS, true),
    SPINS_2W("spins2w", "2W", "Spins vor 2 Perioden", Placement.SPINS, true),
    SPINS_TOTAL("spinsTotal", "Total", "Spins total", Placement.SPINS, false),

    // Roots Music Report
    TREND("trend", "", "Trend gegenüber Vorwoche (▲ ▼ = NEW)", Placement.RANKS, false),
    SUB_GENRE("subGenre", "Sub-Genre", "Sub-Genre laut Quelle", Placement.SPINS, true),
    /** Vollerer Artist-Name fuer die Suche (aus dem Link der Quelle), nur wenn der angezeigte gekuerzt ist. */
    SEARCH_ARTIST("searchArtist", "Suche als", "Artist-Name für die Spotify-Suche", Placement.SPINS, true),

    // Bluegrass Unlimited
    MONTHS_ON_CHART("monthsOnChart", "Monate", "Monate in der Chart", Placement.SPINS, true),

    // Monitor Latino
    IMPRESSIONS("impressions", "Impr.", "Impressionen (Monitor Latino)", Placement.SPINS, false);

    /** Spaltengruppe: neben den Rängen (vor Artist/Titel) oder neben den Spins (danach). */
    public enum Placement { RANKS, SPINS }

    private final String key;
    private final String header;
    private final String title;
    private final Placement placement;
    private final boolean muted;

    ExtraField(String key, String header, String title, Placement placement, boolean muted) {
        this.key = key;
        this.header = header;
        this.title = title;
        this.placement = placement;
        this.muted = muted;
    }

    public String key() {
        return key;
    }

    public String header() {
        return header;
    }

    public String title() {
        return title;
    }

    public Placement placement() {
        return placement;
    }

    public boolean muted() {
        return muted;
    }

    public static Optional<ExtraField> byKey(String key) {
        return Arrays.stream(values()).filter(f -> f.key.equals(key)).findFirst();
    }
}
