package ch.chris.chartlists.chart;

/**
 * Wandelt das HTML einer Quelle in eine {@link ParsedChart}.
 * Pro Website-Layout eine Implementierung; welche zustaendig ist, steht in
 * {@code CHART.PARSER}.
 */
public interface ChartParser {

    /** Schluessel, wie er in {@code CHART.PARSER} steht, z.B. "BGT_CHART". */
    String type();

    /** @throws ChartParseException wenn die erwartete Struktur fehlt */
    ParsedChart parse(String html);

}
