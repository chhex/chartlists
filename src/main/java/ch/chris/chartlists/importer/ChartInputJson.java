package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import ch.chris.chartlists.list.ChartEntry;
import ch.chris.chartlists.list.ChartList;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The input format {@value #FORMAT} as JSON: one edition of a chart as its source publishes it, nothing about
 * Spotify. Every scraper and importer produces this (in memory as {@link ParsedEntry}); this class reads and
 * writes its JSON form. Schema: {@code docs/formats/chartlists.input-1.schema.json}.
 * <p>
 * Three parts of data – {@code chart} (what stays the same), {@code edition} (this one list), {@code entries} –
 * and an optional {@code import} block that tells the importer what to do. The export never writes that block,
 * so an exported file can always be imported again.
 */
public final class ChartInputJson {

    public static final String FORMAT = "chartlists.input/1";
    public static final Set<String> PERIODICITIES = Set.of("WEEKLY", "MONTHLY", "YEARLY", "ONE_OFF");

    /** What the importer does if an edition (same chart and date) already exists. */
    public enum Mode {
        /** Refuse – the default. */
        NEW,
        /** Overwrite. */
        REPLACE,
        /** Nothing if identical, otherwise overwrite – safe to import the same file twice. */
        AUTO
    }

    /** The chart; only {@code code} is required, the rest describes it (and is needed to create it). */
    public record ChartInfo(String code, String name, String periodicity, String sourceName, String sourceUrl,
                            List<String> genres) {
    }

    /** This edition; every field optional. retrievedAt, sourceUrl and origin are informational. */
    public record Edition(String title, LocalDate chartDate, OffsetDateTime releaseAt, String sourceUrl,
                          OffsetDateTime retrievedAt, String origin) {
        static final Edition EMPTY = new Edition(null, null, null, null, null, null);
    }

    /** Instruction to the importer; null fields = not said in the file (the form decides). */
    public record ImportInstruction(Mode mode, Boolean createChart) {
        static final ImportInstruction NONE = new ImportInstruction(null, null);
    }

    public record ChartInput(ChartInfo chart, Edition edition, List<ParsedEntry> entries,
                             ImportInstruction instruction) {
    }

    private ChartInputJson() {
    }

    /** JSON if the first non-blank character is '{'. */
    public static boolean looksLikeJson(byte[] content) {
        for (byte b : content) {
            if (!Character.isWhitespace(b) && b != (byte) 0xEF && b != (byte) 0xBB && b != (byte) 0xBF) {
                return b == '{';
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- read

    public static ChartInput read(ObjectMapper json, byte[] content) {
        JsonNode root;
        try {
            root = json.readTree(content);
        } catch (JsonProcessingException e) {
            throw new ImportException("The JSON could not be read: " + e.getOriginalMessage());
        } catch (IOException e) {
            throw new ImportException("The JSON could not be read: " + e.getMessage());
        }
        if (root == null || !root.isObject()) {
            throw new ImportException("The JSON must be an object with \"format\", \"chart\" and \"entries\".");
        }
        String format = text(root, "format");
        if (!FORMAT.equals(format)) {
            throw new ImportException("Unsupported format \"" + format + "\" – expected \"" + FORMAT + "\".");
        }
        ChartInfo chart = chart(root.get("chart"));
        Edition edition = edition(root.get("edition"));
        JsonNode list = root.get("entries");
        if (list == null || !list.isArray() || list.isEmpty()) {
            throw new ImportException("\"entries\" is missing or empty.");
        }
        List<ParsedEntry> entries = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            entries.add(entry(list.get(i), i + 1));
        }
        return new ChartInput(chart, edition, withTies(entries), instruction(root.get("import")));
    }

    private static ChartInfo chart(JsonNode c) {
        if (c == null || !c.isObject()) {
            throw new ImportException("\"chart\" is missing – it needs at least a \"code\".");
        }
        String code = text(c, "code");
        if (code == null) {
            throw new ImportException("\"chart.code\" is missing.");
        }
        String periodicity = text(c, "periodicity");
        if (periodicity != null && !PERIODICITIES.contains(periodicity)) {
            throw new ImportException("\"chart.periodicity\" must be one of "
                    + String.join(", ", PERIODICITIES.stream().sorted().toList()) + ", not \"" + periodicity + "\".");
        }
        JsonNode source = c.get("source");
        List<String> genres = new ArrayList<>();
        JsonNode g = c.get("genres");
        if (g != null && g.isArray()) {
            g.forEach(n -> {
                if (n.isTextual() && !n.asText().isBlank()) {
                    genres.add(n.asText().trim());
                }
            });
        }
        return new ChartInfo(code, text(c, "name"), periodicity,
                source == null ? null : text(source, "name"), source == null ? null : text(source, "url"),
                List.copyOf(genres));
    }

    private static Edition edition(JsonNode e) {
        if (e == null || e.isNull()) {
            return Edition.EMPTY;
        }
        if (!e.isObject()) {
            throw new ImportException("\"edition\" must be an object.");
        }
        String chartDate = text(e, "chartDate");
        LocalDate date;
        try {
            date = chartDate == null ? null : LocalDate.parse(chartDate);
        } catch (DateTimeParseException ex) {
            throw new ImportException("\"edition.chartDate\" must look like 2026-12-18, not \"" + chartDate + "\".");
        }
        return new Edition(text(e, "title"), date, dateTime(e, "releaseAt"), text(e, "sourceUrl"),
                dateTime(e, "retrievedAt"), text(e, "origin"));
    }

    private static ImportInstruction instruction(JsonNode i) {
        if (i == null || i.isNull()) {
            return ImportInstruction.NONE;
        }
        if (!i.isObject()) {
            throw new ImportException("\"import\" must be an object.");
        }
        String mode = text(i, "mode");
        Mode m = null;
        if (mode != null) {
            try {
                m = Mode.valueOf(mode);
            } catch (IllegalArgumentException ex) {
                throw new ImportException("\"import.mode\" must be NEW, REPLACE or AUTO, not \"" + mode + "\".");
            }
        }
        JsonNode create = i.get("createChart");
        return new ImportInstruction(m, create == null || create.isNull() ? null : create.asBoolean());
    }

    private static ParsedEntry entry(JsonNode e, int position) {
        String where = "Entry " + position + ": ";
        if (!e.isObject()) {
            throw new ImportException(where + "must be an object.");
        }
        String artist = text(e, "artist");
        String title = text(e, "title");
        if (artist == null || title == null) {
            throw new ImportException(where + "artist or title is missing.");
        }
        Integer rank = integer(e, "rank", where);
        Integer spins = integer(e, "spins", where);
        JsonNode tie = e.get("tie");
        Map<String, Object> extra = new LinkedHashMap<>();
        JsonNode x = e.get("extra");
        if (x != null && !x.isNull()) {
            if (!x.isObject()) {
                throw new ImportException(where + "\"extra\" must be an object.");
            }
            x.fields().forEachRemaining(f -> {
                JsonNode v = f.getValue();
                if (v.isIntegralNumber()) {
                    extra.put(f.getKey(), v.intValue());
                } else if (v.isValueNode() && !v.isNull()) {
                    extra.put(f.getKey(), v.asText());
                }
            });
        }
        return new ParsedEntry(position, rank == null ? position : rank, tie != null && tie.asBoolean(),
                text(e, "previous"), artist, title, text(e, "label"), text(e, "songwriters"), spins, extra);
    }

    /** Entries sharing a rank are tied, even if the file doesn't say so. */
    private static List<ParsedEntry> withTies(List<ParsedEntry> entries) {
        Map<Integer, Integer> count = new LinkedHashMap<>();
        entries.forEach(e -> count.merge(e.currentRank(), 1, Integer::sum));
        return entries.stream()
                .map(e -> e.tie() || count.get(e.currentRank()) < 2 ? e
                        : new ParsedEntry(e.position(), e.currentRank(), true, e.previousPeriodRank(), e.artist(),
                        e.songTitle(), e.label(), e.songwriters(), e.periodSpins(), e.extra()))
                .toList();
    }

    // ---------------------------------------------------------------- write

    /**
     * A stored list in the input format – e.g. to correct it and import it again, or as an example.
     * Without an {@code import} block, so re-importing it never depends on an old instruction.
     */
    public static ObjectNode write(ObjectMapper json, Chart chart, ChartList list, OffsetDateTime releaseAt,
                                   List<ChartEntry> entries) {
        ObjectNode root = json.createObjectNode();
        root.put("format", FORMAT);

        ObjectNode c = root.putObject("chart");
        c.put("code", chart.code());
        c.put("name", chart.name());
        c.put("periodicity", chart.periodicity());
        ObjectNode source = c.putObject("source");
        source.put("name", chart.siteName());
        source.put("url", chart.url());
        ArrayNode genres = c.putArray("genres");
        if (chart.genres() != null && !chart.genres().isBlank()) {
            Arrays.stream(chart.genres().split(",")).map(String::trim).filter(s -> !s.isEmpty())
                    .forEach(genres::add);
        }

        ObjectNode e = root.putObject("edition");
        e.put("title", list.title());
        e.put("chartDate", list.chartDate().toString());
        if (releaseAt != null) {
            e.put("releaseAt", releaseAt.toString());
        }
        e.put("sourceUrl", chart.url());
        if (list.scrapedAt() != null) {
            e.put("retrievedAt", list.scrapedAt().toString());
        }
        e.put("origin", list.origin());

        ArrayNode items = root.putArray("entries");
        for (ChartEntry entry : entries) {
            ObjectNode n = items.addObject();
            if (entry.currentRank() != null) {
                n.put("rank", entry.currentRank());
            }
            n.put("tie", entry.tie());
            putIfPresent(n, "previous", entry.previousPeriodRank());
            n.put("artist", entry.artist());
            n.put("title", entry.songTitle());
            putIfPresent(n, "label", entry.label());
            putIfPresent(n, "songwriters", entry.songwriters());
            if (entry.periodSpins() != null) {
                n.put("spins", entry.periodSpins());
            }
            if (!entry.extra().isEmpty()) {
                n.set("extra", json.valueToTree(entry.extra()));
            }
        }
        return root;
    }

    // ---------------------------------------------------------------- helpers

    private static void putIfPresent(ObjectNode n, String field, String value) {
        if (value != null && !value.isBlank()) {
            n.put(field, value);
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String s = v.asText().trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer integer(JsonNode n, String field, String where) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isIntegralNumber()) {
            return v.intValue();
        }
        if (v.isTextual() && v.asText().trim().matches("\\d+")) {
            return Integer.parseInt(v.asText().trim());
        }
        throw new ImportException(where + "\"" + field + "\" must be a whole number, not " + v + ".");
    }

    private static OffsetDateTime dateTime(JsonNode n, String field) {
        String s = text(n, field);
        try {
            return s == null ? null : OffsetDateTime.parse(s);
        } catch (DateTimeParseException e) {
            throw new ImportException("\"edition." + field + "\" must look like 2026-12-18T08:00:00-06:00, not \""
                    + s + "\".");
        }
    }
}
