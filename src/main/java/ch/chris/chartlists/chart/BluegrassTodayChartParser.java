package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser fuer die Airplay-Charts von bluegrasstoday.com (Stand Layout Nov 2026,
 * WordPress-Plugin "bluegrass-today-2026-plugin").
 * <p>
 * Struktur pro Zeile ({@code div.bgt-chart table tbody tr}), 8 Zellen:
 * <pre>
 *  0: Rang 2W   1: Rang LW   2: Rang TW ("*26" = Tie)
 *  3: &lt;strong&gt;ARTIST&lt;/strong&gt;&lt;br&gt;&lt;strong&gt;Titel&lt;/strong&gt;
 *     &lt;span&gt;(Label)&lt;br&gt;Songwriter&lt;/span&gt;
 *  4-7: Spins TW, LW, 2W, Total (koennen leer sein)
 * </pre>
 * Das Chart-Datum steht im Kopf: {@code <h4>Posted November 27, 2026<br>...}.
 * Vermutlich nutzen Grassicana und Gospel dasselbe Layout - das pruefen wir in Schritt 3.
 */
@Component
public class BluegrassTodayChartParser implements ChartParser {

    public static final String TYPE = "BGT_CHART";

    private static final Pattern POSTED =
            Pattern.compile("Posted\\s+([A-Za-z]+\\s+\\d{1,2},\\s+\\d{4})");
    private static final DateTimeFormatter POSTED_DATE =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US);

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public ParsedChart parse(String html) {
        Document doc = Jsoup.parse(html);

        Element table = doc.selectFirst("div.bgt-chart table");
        if (table == null) {
            throw new ChartParseException("Keine Chart-Tabelle (div.bgt-chart table) gefunden");
        }

        LocalDate chartDate = parseChartDate(table);

        Elements rows = table.select("tbody > tr");
        List<ParsedEntry> entries = new ArrayList<>(rows.size());
        int position = 0;
        for (Element row : rows) {
            Elements cells = row.select("> td");
            if (cells.size() < 8) {
                continue; // keine Datenzeile
            }
            position++;
            entries.add(parseRow(position, cells));
        }

        if (entries.isEmpty()) {
            throw new ChartParseException("Chart-Tabelle gefunden, aber keine Eintraege");
        }
        return new ParsedChart(chartDate, List.copyOf(entries));
    }

    private LocalDate parseChartDate(Element table) {
        Element heading = table.selectFirst("thead h4");
        String text = heading != null ? heading.text() : "";
        Matcher m = POSTED.matcher(text);
        if (!m.find()) {
            throw new ChartParseException("Chart-Datum ('Posted ...') nicht gefunden in: '" + text + "'");
        }
        String dateText = m.group(1).replaceAll("\\s+", " ");
        try {
            return LocalDate.parse(dateText, POSTED_DATE);
        } catch (DateTimeParseException e) {
            throw new ChartParseException("Chart-Datum nicht lesbar: '" + dateText + "'", e);
        }
    }

    private ParsedEntry parseRow(int position, Elements cells) {
        String rank2w = blankToNull(cells.get(0).text());
        String rankLw = blankToNull(cells.get(1).text());
        String rankTwRaw = cells.get(2).text().trim();
        boolean tie = rankTwRaw.startsWith("*");

        Element info = cells.get(3);
        Elements strongs = info.select("> strong");
        if (strongs.size() < 2) {
            throw new ChartParseException("Zeile " + position + ": Artist/Titel nicht gefunden");
        }
        String artist = strongs.get(0).text().trim();
        String title = strongs.get(1).text().trim();

        String label = null;
        String songwriters = null;
        Element span = info.selectFirst("> span");
        if (span != null) {
            String[] parts = splitAtFirstBr(span);
            label = stripParens(parts[0]);
            songwriters = blankToNull(parts[1]);
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put(ExtraField.TWO_WEEKS_AGO_RANK.key(), rank2w);
        extra.put(ExtraField.SPINS_LW.key(), toInt(cells.get(5).text()));
        extra.put(ExtraField.SPINS_2W.key(), toInt(cells.get(6).text()));
        extra.put(ExtraField.SPINS_TOTAL.key(), toInt(cells.get(7).text()));
        return new ParsedEntry(
                position,
                toInt(rankTwRaw.replace("*", "")),
                tie,
                rankLw,
                artist,
                title,
                label,
                songwriters,
                toInt(cells.get(4).text()),
                extra);
    }

    /** Text vor und nach dem ersten &lt;br&gt; im Span: [Label, Songwriter]. */
    private static String[] splitAtFirstBr(Element span) {
        StringBuilder before = new StringBuilder();
        StringBuilder after = new StringBuilder();
        boolean seenBr = false;
        for (Node node : span.childNodes()) {
            if (node instanceof Element el && "br".equals(el.tagName())) {
                seenBr = true;
            } else if (node instanceof TextNode tn) {
                (seenBr ? after : before).append(tn.text()).append(' ');
            } else if (node instanceof Element el) {
                (seenBr ? after : before).append(el.text()).append(' ');
            }
        }
        return new String[]{normalize(before.toString()), normalize(after.toString())};
    }

    private static String stripParens(String s) {
        String t = normalize(s);
        if (t.startsWith("(") && t.endsWith(")")) {
            t = t.substring(1, t.length() - 1).trim();
        }
        return blankToNull(t);
    }

    private static String normalize(String s) {
        return s == null ? "" : s.replace(' ', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String blankToNull(String s) {
        String t = normalize(s);
        return t.isEmpty() ? null : t;
    }

    private static Integer toInt(String s) {
        String t = normalize(s);
        if (t.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(t);
        } catch (NumberFormatException e) {
            return null; // z.B. "D" oder "R"
        }
    }

}
