package ch.chris.chartlists.source;

/** Eine Website/Chart, die gescrapt wird. */
public record Source(long id, String code, String name, String url, String parser, int minEntries) {
}
