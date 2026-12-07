package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Parser fuer die Song-Charts von rootsmusicreport.com (Stand Layout Dez 2026) - ein Parser fuer alle
 * Genres, z.B. {@code /charts/view/song/genre/bluegrass/weekly}.
 * <p>
 * Eine schlichte Tabelle; die Spalten werden ueber die Kopfzeile gefunden:
 * <pre>
 *  (leer): Trend ▲ / ▼ / *NEW* / -     TW: Rang     LW: Rang Vorwoche oder "-"
 *  Song Title     Band/Artist Name: &lt;a href="/bands/view/{id}/{slug}"&gt;Name&lt;/a&gt;     Sub Genre
 * </pre>
 * Kein Label, keine Spins, keine Ties. Das Datum steht im Titel: "for the Week of Nov 28, 2026".
 * <p>
 * Angezeigte Artist-Namen sind teils gekuerzt ("Bronwyn" statt "Bronwyn Keith-Hynes"). Ist der Name ein
 * Anfang des Slugs, wird der Slug als Suchname in {@code EXTRA.searchArtist} mitgegeben.
 */
@Component
public class RootsMusicReportChartParser implements ChartParser {

    public static final String TYPE = "RMR_SONG_CHART";

    private static final Pattern WEEK_OF =
            Pattern.compile("Week of\\s+([A-Za-z]{3,9}\\.?\\s+\\d{1,2},\\s+\\d{4})");
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US),
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US));
    private static final Pattern BAND_SLUG = Pattern.compile("/bands/view/\\d+/([a-z0-9-]+)");

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public ParsedChart parse(String html) {
        Document doc = Jsoup.parse(html);
        LocalDate chartDate = chartDate(doc);

        Element table = doc.select("table").stream()
                .filter(t -> t.text().contains("Song Title") && t.text().contains("TW"))
                .findFirst()
                .orElseThrow(() -> new ChartParseException("Keine Chart-Tabelle (Spalten TW / Song Title) gefunden"));

        Map<String, Integer> col = columns(table);
        for (String required : List.of("TW", "LW", "Song Title", "Band/Artist Name")) {
            if (!col.containsKey(required)) {
                throw new ChartParseException("Spalte '" + required + "' fehlt - Layout geaendert? Gefunden: "
                        + col.keySet());
            }
        }

        List<ParsedEntry> entries = new ArrayList<>();
        for (Element row : table.select("tr")) {
            Elements cells = row.select("> td");
            if (cells.size() < col.size()) {
                continue;   // Kopfzeile oder unvollstaendig
            }
            entries.add(entry(entries.size() + 1, cells, col));
        }
        if (entries.isEmpty()) {
            throw new ChartParseException("Tabelle ohne Eintraege");
        }
        return new ParsedChart(chartDate, entries);
    }

    /** Spaltentitel -> Index; die leere erste Spalte heisst "Trend". */
    private static Map<String, Integer> columns(Element table) {
        Element header = table.select("tr").stream()
                .filter(r -> !r.select("> th").isEmpty())
                .findFirst()
                .orElseThrow(() -> new ChartParseException("Keine Kopfzeile in der Chart-Tabelle"));
        Map<String, Integer> col = new HashMap<>();
        Elements ths = header.select("> th");
        for (int i = 0; i < ths.size(); i++) {
            String name = ths.get(i).text().trim();
            col.put(name.isEmpty() ? "Trend" : name, i);
        }
        return col;
    }

    private static ParsedEntry entry(int position, Elements cells, Map<String, Integer> col) {
        String artist = cells.get(col.get("Band/Artist Name")).text().trim();
        String title = cells.get(col.get("Song Title")).text().trim();
        if (artist.isEmpty() || title.isEmpty()) {
            throw new ChartParseException("Zeile " + position + ": Artist oder Titel leer");
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        if (col.containsKey("Trend")) {
            extra.put(ExtraField.TREND.key(), trend(cells.get(col.get("Trend")).text()));
        }
        if (col.containsKey("Sub Genre")) {
            String sub = cells.get(col.get("Sub Genre")).text().trim();
            extra.put(ExtraField.SUB_GENRE.key(), sub.isEmpty() ? null : sub);
        }
        Element link = cells.get(col.get("Band/Artist Name")).selectFirst("a[href]");
        extra.put(ExtraField.SEARCH_ARTIST.key(), link == null ? null : fullNameFromSlug(artist, link.attr("href")));

        return new ParsedEntry(
                position,
                toInt(cells.get(col.get("TW")).text()),
                false,
                rank(cells.get(col.get("LW")).text()),
                artist,
                title,
                null,
                null,
                null,
                extra);
    }

    /** ▲ / ▼ / NEW / = (unveraendert, auf der Seite "-") */
    static String trend(String raw) {
        String t = raw == null ? "" : raw.trim();
        if (t.contains("NEW")) {
            return "NEW";
        }
        if (t.contains("▲")) {
            return "▲";
        }
        if (t.contains("▼")) {
            return "▼";
        }
        return t.equals("-") ? "=" : null;
    }

    /**
     * Vollen Namen aus dem Slug, wenn der angezeigte Name nur dessen Anfang ist
     * ("Bronwyn" + "bronwyn-keith-hynes" -> "Bronwyn Keith Hynes"). Sonst null - auch wenn der Slug
     * kuerzer ist ("Daniel Grindstaff &amp; The Uptown Troubadours" + "daniel-grindstaff").
     */
    static String fullNameFromSlug(String displayed, String href) {
        Matcher m = BAND_SLUG.matcher(href == null ? "" : href);
        if (!m.find()) {
            return null;
        }
        String[] slug = m.group(1).split("-");
        String[] shown = displayed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim().split("\\s+");
        if (shown.length == 0 || shown[0].isEmpty() || slug.length <= shown.length) {
            return null;
        }
        for (int i = 0; i < shown.length; i++) {
            if (!shown[i].equals(slug[i])) {
                return null;
            }
        }
        return Arrays.stream(slug)
                .map(w -> w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1))
                .collect(Collectors.joining(" "));
    }

    private static LocalDate chartDate(Document doc) {
        Element titleEl = doc.selectFirst("#page_title");
        String text = (titleEl != null ? titleEl.text() : "") + " " + doc.title();
        Matcher m = WEEK_OF.matcher(text);
        if (!m.find()) {
            throw new ChartParseException("Kein Chart-Datum ('Week of ...') gefunden");
        }
        String raw = m.group(1).replace(".", "").replaceAll("\\s+", " ");
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(raw, f);
            } catch (DateTimeParseException e) {
                // naechstes Format
            }
        }
        throw new ChartParseException("Chart-Datum nicht lesbar: " + raw);
    }

    /** "-" = nicht in der Vorwoche -> null; sonst die Zahl als Text (roh, wie bei Bluegrass Today). */
    private static String rank(String raw) {
        String t = raw == null ? "" : raw.trim();
        return t.isEmpty() || t.equals("-") ? null : t;
    }

    private static Integer toInt(String raw) {
        String t = raw == null ? "" : raw.replaceAll("[^0-9]", "");
        return t.isEmpty() ? null : Integer.valueOf(t);
    }
}
