package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Monitor Latino (charts.monitorlatino.com), layout Dec 2026. The table is rendered in the browser
 * (Knockout); the data sits in the page as an HTML-escaped JSON array:
 * <pre>
 *   var result = '[{&amp;quot;rank&amp;quot;:1,&amp;quot;artista&amp;quot;:…}]'.replace(/&amp;quot;/g, '"');
 * </pre>
 * Per entry: rank, artista ("X ft Y"), tema, sello (label), result (impressions, e.g. "48.65k"),
 * periodo ("Del 1 de Enero al 30 de Noviembre de 2026"). Equal ranks are ties.
 * <p>
 * The list date is the end of the period: the annual chart is a running total that grows during the
 * year, so every update becomes a new list (and the playlist follows it).
 */
@Component
public class MonitorLatinoChartParser implements ChartParser {

    public static final String TYPE = "MONITOR_LATINO";

    private static final Pattern START = Pattern.compile("var\\s+result\\s*=\\s*'");
    private static final Pattern PERIOD_END = Pattern.compile(
            "al\\s+(\\d{1,2})\\s+de\\s+([A-Za-zÁÉÍÓÚáéíóú]+)\\s+de\\s+(\\d{4})\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FEAT = Pattern.compile("\\s+(?:ft\\.?|feat\\.?|featuring)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("enero", 1), Map.entry("febrero", 2), Map.entry("marzo", 3), Map.entry("abril", 4),
            Map.entry("mayo", 5), Map.entry("junio", 6), Map.entry("julio", 7), Map.entry("agosto", 8),
            Map.entry("septiembre", 9), Map.entry("setiembre", 9), Map.entry("octubre", 10),
            Map.entry("noviembre", 11), Map.entry("diciembre", 12));

    private final ObjectMapper json = new ObjectMapper();

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public ParsedChart parse(String html) {
        JsonNode data = data(html);
        if (!data.isArray() || data.isEmpty()) {
            throw new ChartParseException("Monitor Latino: keine Einträge in 'var result'");
        }

        Map<Integer, Integer> rankCount = new HashMap<>();
        data.forEach(n -> rankCount.merge(n.path("rank").asInt(), 1, Integer::sum));

        LocalDate chartDate = periodEnd(data.get(0).path("periodo").asText(""));
        List<ParsedEntry> entries = new ArrayList<>(data.size());
        int position = 0;
        for (JsonNode n : data) {
            String artist = clean(n.path("artista").asText(""));
            String title = clean(n.path("tema").asText(""));
            if (artist.isEmpty() || title.isEmpty()) {
                continue;
            }
            position++;
            int rank = n.path("rank").asInt();
            Map<String, Object> extra = new LinkedHashMap<>();
            String impressions = clean(n.path("result").asText(""));
            if (!impressions.isEmpty()) {
                extra.put(ExtraField.IMPRESSIONS.key(), impressions);
            }
            // "Wilbert Taveras ft Willito Otero": search for the main artist only
            String[] parts = FEAT.split(artist, 2);
            if (parts.length > 1) {
                extra.put(ExtraField.SEARCH_ARTIST.key(), parts[0].trim());
            }
            String label = clean(n.path("sello").asText(""));
            entries.add(new ParsedEntry(position, rank, rankCount.get(rank) > 1, null, artist, title,
                    label.isEmpty() ? null : label, null, null, extra));
        }
        if (entries.isEmpty()) {
            throw new ChartParseException("Monitor Latino: keine Einträge mit Artist und Titel");
        }
        return new ParsedChart(chartDate, List.copyOf(entries));
    }

    private JsonNode data(String html) {
        Matcher m = START.matcher(html);
        if (!m.find()) {
            throw new ChartParseException("Monitor Latino: 'var result' nicht gefunden – Layout geändert?");
        }
        int from = m.end();
        int to = from;
        while (to < html.length() && !(html.charAt(to) == '\'' && html.charAt(to - 1) != '\\')) {
            to++;
        }
        String escaped = html.substring(from, to).replace("\\'", "'");
        try {
            return json.readTree(Parser.unescapeEntities(escaped, false));
        } catch (Exception e) {
            throw new ChartParseException("Monitor Latino: Daten nicht lesbar (" + e.getMessage() + ")", e);
        }
    }

    static LocalDate periodEnd(String periodo) {
        Matcher m = PERIOD_END.matcher(periodo.trim());
        if (!m.find()) {
            throw new ChartParseException("Monitor Latino: Zeitraum nicht lesbar: '" + periodo + "'");
        }
        Integer month = MONTHS.get(m.group(2).toLowerCase(Locale.ROOT));
        if (month == null) {
            throw new ChartParseException("Monitor Latino: Monat nicht lesbar: '" + m.group(2) + "'");
        }
        return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)));
    }

    /** Trims and drops stray trailing underscores ("Rompecintura_"). */
    private static String clean(String s) {
        return s.replace(' ', ' ').replaceAll("\\s+", " ").trim().replaceAll("_+$", "").trim();
    }
}
