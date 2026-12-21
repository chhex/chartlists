package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import ch.chris.chartlists.list.ChartEntry;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The input format {@value #FORMAT} as JSON: what a chart source says, nothing about Spotify.
 * Every scraper and importer produces this (in memory as {@link ParsedEntry}); this class reads and writes its
 * JSON form. Schema: {@code docs/formats/chartlists.input-1.schema.json}.
 * <pre>
 * { "format": "chartlists.input/1", "chart": "BGT_WEEKLY", "chartDate": "2026-12-18",
 *   "releaseAt": "2026-12-18T08:00:00-06:00",
 *   "entries": [ { "rank": 1, "tie": false, "previous": "2", "artist": "…", "title": "…", "label": "…",
 *                  "songwriters": "…", "spins": 210, "extra": { "twoWeeksAgoRank": "3" } } ] }
 * </pre>
 * Only {@code format} and {@code entries} (with artist and title) are required. The order of the entries is the
 * list order; without a rank, the position is the rank.
 */
public final class ChartInputJson {

    public static final String FORMAT = "chartlists.input/1";

    /** Content of an input file; chart, chartDate and releaseAt are null when the file doesn't say. */
    public record ChartInput(String chart, LocalDate chartDate, OffsetDateTime releaseAt, List<ParsedEntry> entries) {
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
            throw new ImportException("The JSON must be an object with \"format\" and \"entries\".");
        }
        String format = text(root, "format");
        if (!FORMAT.equals(format)) {
            throw new ImportException("Unsupported format \"" + format + "\" – expected \"" + FORMAT + "\".");
        }
        JsonNode list = root.get("entries");
        if (list == null || !list.isArray() || list.isEmpty()) {
            throw new ImportException("\"entries\" is missing or empty.");
        }
        List<ParsedEntry> entries = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            entries.add(entry(list.get(i), i + 1));
        }
        return new ChartInput(text(root, "chart"), date(root), releaseAt(root), withTies(entries));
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

    /** A stored list in the input format – e.g. as a starting point for a corrected or a hand-made list. */
    public static ObjectNode write(ObjectMapper json, String chartCode, LocalDate chartDate, OffsetDateTime releaseAt,
                                   List<ChartEntry> entries) {
        ObjectNode root = json.createObjectNode();
        root.put("format", FORMAT);
        root.put("chart", chartCode);
        root.put("chartDate", chartDate == null ? null : chartDate.toString());
        if (releaseAt != null) {
            root.put("releaseAt", releaseAt.toString());
        }
        ArrayNode list = root.putArray("entries");
        for (ChartEntry e : entries) {
            ObjectNode n = list.addObject();
            if (e.currentRank() != null) {
                n.put("rank", e.currentRank());
            }
            n.put("tie", e.tie());
            putIfPresent(n, "previous", e.previousPeriodRank());
            n.put("artist", e.artist());
            n.put("title", e.songTitle());
            putIfPresent(n, "label", e.label());
            putIfPresent(n, "songwriters", e.songwriters());
            if (e.periodSpins() != null) {
                n.put("spins", e.periodSpins());
            }
            if (!e.extra().isEmpty()) {
                n.set("extra", json.valueToTree(e.extra()));
            }
        }
        return root;
    }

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

    private static LocalDate date(JsonNode root) {
        String s = text(root, "chartDate");
        try {
            return s == null ? null : LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw new ImportException("\"chartDate\" must look like 2026-12-18, not \"" + s + "\".");
        }
    }

    private static OffsetDateTime releaseAt(JsonNode root) {
        String s = text(root, "releaseAt");
        try {
            return s == null ? null : OffsetDateTime.parse(s);
        } catch (DateTimeParseException e) {
            throw new ImportException("\"releaseAt\" must look like 2026-12-18T08:00:00-06:00, not \"" + s + "\".");
        }
    }
}
