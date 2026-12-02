package ch.chris.chartlists.source;

/**
 * Wandelt das HTML einer Quelle in eine {@link ParsedChart}.
 * Pro Website-Layout eine Implementierung; welche zustaendig ist, steht in
 * {@code source.parser}.
 */
public interface ChartParser {

    /** Schluessel, wie er in {@code source.parser} steht, z.B. "BGT_CHART". */
    String type();

    /** @throws ChartParseException wenn die erwartete Struktur fehlt */
    ParsedChart parse(String html);

}
