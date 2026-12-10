package ch.chris.chartlists.chart;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser fuer die "Bluegrass Unlimited Top 30" (National Bluegrass Survey), veroeffentlicht monatlich auf
 * bluegrasscountry.org. Stand Layout Dez 2026 - von Hand gepflegt, darum tolerant:
 * <pre>
 * &lt;p&gt;Here are the top bluegrass songs for &lt;strong&gt;November 2026&lt;/strong&gt;, ...&lt;/p&gt;
 * &lt;ol&gt;
 *   &lt;li&gt;&lt;strong&gt;Titel&lt;/strong&gt; – Artist (#3 last month, 6 months on the chart)&lt;/li&gt;   erster Eintrag lang
 *   &lt;li&gt;&lt;strong&gt;Titel&lt;/strong&gt; – Artist (4, 13)&lt;/li&gt;                               Vormonat, Monate
 *   &lt;li&gt;&lt;strong&gt;Titel – &lt;/strong&gt;Artist (-, 1)&lt;/li&gt;                               Strich in strong, neu
 *   &lt;li&gt;&lt;strong&gt;Titel &lt;/strong&gt;Artist (T30, 2)&lt;/li&gt;                                ohne Strich, Vormonat-Tie
 *   &lt;li&gt;(tie). &lt;strong&gt;Titel&lt;/strong&gt; – Artist (-, 1)&lt;/li&gt;                          Tie diesen Monat
 * &lt;/ol&gt;
 * &lt;hr/&gt;&lt;p&gt;Last month's top 30 – October 2026&lt;/p&gt;&lt;ol&gt;...&lt;/ol&gt;                   wird ignoriert
 * </pre>
 * Rang = Position in der Liste; aufeinanderfolgende "(tie)"-Eintraege teilen den Rang des ersten.
 * Vormonat "T30" wird wie bei Bluegrass Today als "*30" gespeichert.
 */
@Component
public class BluegrassUnlimitedChartParser implements ChartParser {

    public static final String TYPE = "BU_TOP30";

    private static final Pattern MONTH = Pattern.compile("songs for\\s+([A-Za-z]+\\s+\\d{4})", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US);
    private static final Pattern TIE_PREFIX = Pattern.compile("^\\(tie\\)\\.?\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern DASHES = Pattern.compile("^[\\s\\u2013\\u2014-]+|[\\s\\u2013\\u2014-]+$");
    private static final Pattern TRAILING_PAREN = Pattern.compile("^(.*?)\\s*\\(([^()]*)\\)\\s*$");
    private static final Pattern PREVIOUS = Pattern.compile("^#?\\s*(T)?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTHS = Pattern.compile("(\\d+)");

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public ParsedChart parse(String html) {
        Document doc = Jsoup.parse(html);

        Element intro = doc.select("p").stream()
                .filter(p -> MONTH.matcher(p.text()).find())
                .findFirst()
                .orElseThrow(() -> new ChartParseException("Einleitung 'top bluegrass songs for <Monat>' nicht gefunden"));
        LocalDate chartDate = month(intro.text());

        Element list = intro.nextElementSiblings().stream()
                .filter(e -> e.tagName().equals("ol"))
                .findFirst()
                .orElseThrow(() -> new ChartParseException("Keine Liste (<ol>) nach der Einleitung"));

        List<ParsedEntry> entries = new ArrayList<>();
        Integer tieRank = null;
        for (Element li : list.select("> li")) {
            int position = entries.size() + 1;
            boolean tie = TIE_PREFIX.matcher(li.text().trim()).find();
            int rank = tie ? (tieRank != null ? tieRank : position) : position;
            tieRank = tie ? Integer.valueOf(rank) : null;
            entries.add(entry(position, rank, tie, li));
        }
        if (entries.isEmpty()) {
            throw new ChartParseException("Liste ohne Eintraege");
        }
        return new ParsedChart(chartDate, entries);
    }

    private static ParsedEntry entry(int position, int rank, boolean tie, Element li) {
        Element strong = li.selectFirst("strong");
        if (strong == null) {
            throw new ChartParseException("Eintrag " + position + ": kein fetter Titel - " + li.text());
        }
        String title = trimDashes(strong.text());

        // alles nach dem Titel: "– Artist (vormonat, monate)"
        StringBuilder rest = new StringBuilder();
        boolean after = false;
        for (Node n : li.childNodes()) {
            if (n == strong) {
                after = true;
            } else if (after) {
                rest.append(n instanceof TextNode t ? t.text() : n instanceof Element e ? e.text() : "");
            }
        }
        String artist = trimDashes(rest.toString());
        String previous = null;
        Integer months = null;
        Matcher paren = TRAILING_PAREN.matcher(artist);
        if (paren.matches()) {
            artist = trimDashes(paren.group(1));
            String[] parts = paren.group(2).split(",");
            previous = previous(parts[0]);
            if (parts.length > 1) {
                Matcher m = MONTHS.matcher(parts[1]);
                months = m.find() ? Integer.valueOf(m.group(1)) : null;
            }
        }
        if (title.isEmpty() || artist.isEmpty()) {
            throw new ChartParseException("Eintrag " + position + ": Titel oder Artist leer - " + li.text());
        }

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put(ExtraField.MONTHS_ON_CHART.key(), months);
        return new ParsedEntry(position, rank, tie, previous, artist, title, null, null, null, extra);
    }

    /** "#3 last month" -> "3", "T30" -> "*30", "-" -> null */
    static String previous(String raw) {
        Matcher m = PREVIOUS.matcher(raw == null ? "" : raw.trim());
        if (!m.find()) {
            return null;
        }
        return (m.group(1) != null ? "*" : "") + m.group(2);
    }

    static LocalDate month(String text) {
        Matcher m = MONTH.matcher(text);
        if (!m.find()) {
            throw new ChartParseException("Monat nicht gefunden: " + text);
        }
        try {
            return YearMonth.parse(m.group(1).trim(), MONTH_YEAR).atDay(1);
        } catch (DateTimeParseException e) {
            throw new ChartParseException("Monat nicht lesbar: " + m.group(1));
        }
    }

    private static String trimDashes(String s) {
        return DASHES.matcher(s.replace(' ', ' ')).replaceAll("").trim();
    }
}
