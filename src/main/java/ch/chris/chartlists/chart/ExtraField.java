package ch.chris.chartlists.chart;

import java.util.Arrays;
import java.util.Optional;

/**
 * Bekannte quellspezifische Felder in {@code CHART_ENTRY.EXTRA}: Schluessel, Spaltentitel und wo die Spalte
 * in der Listen-Ansicht steht. Unbekannte Schluessel werden generisch am Ende angezeigt.
 */
public enum ExtraField {

    // Bluegrass Today
    TWO_WEEKS_AGO_RANK("twoWeeksAgoRank", "2W", "Rank 2 weeks ago", Placement.RANKS, true),
    SPINS_LW("spinsLw", "LW", "Spins previous period", Placement.SPINS, true),
    SPINS_2W("spins2w", "2W", "Spins 2 periods ago", Placement.SPINS, true),
    SPINS_TOTAL("spinsTotal", "Total", "Spins total", Placement.SPINS, false),

    // Roots Music Report
    TREND("trend", "", "Trend vs. previous week (▲ ▼ = NEW)", Placement.RANKS, false),
    SUB_GENRE("subGenre", "Sub-Genre", "Sub-genre according to the source", Placement.SPINS, true),
    /** Vollerer Artist-Name fuer die Suche (aus dem Link der Quelle), nur wenn der angezeigte gekuerzt ist. */
    SEARCH_ARTIST("searchArtist", "Searched as", "Artist name used for the Spotify search", Placement.SPINS, true),

    // Bluegrass Unlimited
    MONTHS_ON_CHART("monthsOnChart", "Months", "Months on the chart", Placement.SPINS, true),

    // Monitor Latino
    IMPRESSIONS("impressions", "Impr.", "Impressions (Monitor Latino)", Placement.SPINS, false);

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
