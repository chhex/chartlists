package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a chart list from a spreadsheet (.xlsx/.xls, first sheet) or a CSV file.
 * <p>
 * Columns are recognised by their header, in any order; the header row may be preceded by a few title rows.
 * Required: artist and title. Optional: rank (otherwise the row order), last week/month, label.
 * A rank written as "*20", "20*" or "T20" – or the same rank as the neighbour – marks a tie.
 */
public final class ListFileReader {

    public static final class ImportException extends RuntimeException {
        public ImportException(String message) {
            super(message);
        }
    }

    enum Column { RANK, PREVIOUS, ARTIST, TITLE, LABEL }

    /** Header texts per column, compared lower case without spaces and punctuation ("Last Week" → "lastweek"). */
    private static final Map<String, Column> HEADERS = new HashMap<>();

    static {
        for (String h : List.of("rank", "tw", "thisweek", "tm", "thismonth", "pos", "position", "#", "no", "nr",
                "place", "ranking")) {
            HEADERS.put(h, Column.RANK);
        }
        for (String h : List.of("lw", "lastweek", "lm", "lastmonth", "prev", "previous", "last", "ly", "lastyear")) {
            HEADERS.put(h, Column.PREVIOUS);
        }
        for (String h : List.of("artist", "artists", "performer", "act", "artistname")) {
            HEADERS.put(h, Column.ARTIST);
        }
        for (String h : List.of("title", "song", "songtitle", "track", "tracktitle", "songname")) {
            HEADERS.put(h, Column.TITLE);
        }
        for (String h : List.of("label", "labels", "recordlabel")) {
            HEADERS.put(h, Column.LABEL);
        }
    }

    private static final int MAX_HEADER_ROW = 15;
    private static final Pattern RANK = Pattern.compile("^(\\*|t|=)?\\s*(\\d+)\\s*(\\*|t|=)?$", Pattern.CASE_INSENSITIVE);

    private ListFileReader() {
    }

    public static List<ParsedEntry> read(String filename, byte[] content) {
        if (content == null || content.length == 0) {
            throw new ImportException("The file is empty.");
        }
        List<List<String>> rows = isSpreadsheet(filename, content) ? spreadsheetRows(content) : csvRows(content);
        return entries(rows);
    }

    /** xlsx is a zip ("PK"), xls an OLE2 file (D0 CF 11 E0); the name decides only if the content is unclear. */
    private static boolean isSpreadsheet(String filename, byte[] c) {
        if (c.length >= 4 && c[0] == 'P' && c[1] == 'K') {
            return true;
        }
        if (c.length >= 4 && (c[0] & 0xff) == 0xD0 && (c[1] & 0xff) == 0xCF && (c[2] & 0xff) == 0x11
                && (c[3] & 0xff) == 0xE0) {
            return true;
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        return name.endsWith(".xlsx") || name.endsWith(".xls");
    }

    private static List<List<String>> spreadsheetRows(byte[] content) {
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            if (wb.getNumberOfSheets() == 0) {
                throw new ImportException("The spreadsheet has no sheets.");
            }
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter format = new DataFormatter(Locale.ENGLISH);
            List<List<String>> rows = new ArrayList<>();
            for (Row row : sheet) {
                List<String> cells = new ArrayList<>();
                for (int i = 0; i < Math.max(0, row.getLastCellNum()); i++) {
                    Cell cell = row.getCell(i);
                    cells.add(cell == null ? "" : format.formatCellValue(cell).trim());
                }
                rows.add(cells);
            }
            return rows;
        } catch (IOException | RuntimeException e) {
            if (e instanceof ImportException ie) {
                throw ie;
            }
            throw new ImportException("The spreadsheet could not be read: " + e.getMessage());
        }
    }

    /** CSV with comma, semicolon or tab (whichever the first line uses most); double quotes as in Excel. */
    static List<List<String>> csvRows(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        String firstLine = text.lines().findFirst().orElse("");
        char sep = ',';
        long best = firstLine.chars().filter(ch -> ch == ',').count();
        for (char candidate : new char[]{';', '\t'}) {
            long n = firstLine.chars().filter(ch -> ch == candidate).count();
            if (n > best) {
                best = n;
                sep = candidate;
            }
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    cell.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == sep) {
                row.add(cell.toString().trim());
                cell.setLength(0);
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString().trim());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(ch);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString().trim());
            rows.add(row);
        }
        return rows;
    }

    static List<ParsedEntry> entries(List<List<String>> rows) {
        int headerRow = -1;
        Map<Column, Integer> columns = Map.of();
        for (int r = 0; r < Math.min(rows.size(), MAX_HEADER_ROW); r++) {
            Map<Column, Integer> found = columns(rows.get(r));
            if (found.containsKey(Column.ARTIST) && found.containsKey(Column.TITLE)) {
                headerRow = r;
                columns = found;
                break;
            }
        }
        if (headerRow < 0) {
            throw new ImportException("No header row with an artist and a title column found in the first "
                    + MAX_HEADER_ROW + " rows. Recognised headers: e.g. Rank / TW, LW / LM, Artist, Title / Song, Label.");
        }

        List<ParsedEntry> entries = new ArrayList<>();
        for (int r = headerRow + 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String artist = cell(row, columns.get(Column.ARTIST));
            String title = cell(row, columns.get(Column.TITLE));
            if (artist.isEmpty() && title.isEmpty()) {
                continue;
            }
            int line = r + 1;
            if (artist.isEmpty() || title.isEmpty()) {
                throw new ImportException("Row " + line + ": artist or title is missing.");
            }
            int position = entries.size() + 1;
            Integer rank = position;
            boolean tie = false;
            if (columns.containsKey(Column.RANK)) {
                String raw = cell(row, columns.get(Column.RANK));
                Matcher m = RANK.matcher(raw);
                if (!m.matches()) {
                    throw new ImportException("Row " + line + ": rank \"" + raw + "\" is not a number.");
                }
                rank = Integer.parseInt(m.group(2));
                tie = m.group(1) != null || m.group(3) != null;
            }
            String previous = blankToNull(cell(row, columns.get(Column.PREVIOUS)));
            String label = blankToNull(cell(row, columns.get(Column.LABEL)));
            entries.add(new ParsedEntry(position, rank, tie, previous, artist, title, label, null, null, Map.of()));
        }
        if (entries.isEmpty()) {
            throw new ImportException("The file has a header row but no songs.");
        }
        return withTiesFromEqualRanks(entries);
    }

    /** Entries sharing a rank are tied, even if the file doesn't mark them. */
    private static List<ParsedEntry> withTiesFromEqualRanks(List<ParsedEntry> entries) {
        Map<Integer, Integer> count = new HashMap<>();
        entries.forEach(e -> count.merge(e.currentRank(), 1, Integer::sum));
        return entries.stream()
                .map(e -> e.tie() || count.get(e.currentRank()) < 2 ? e
                        : new ParsedEntry(e.position(), e.currentRank(), true, e.previousPeriodRank(), e.artist(),
                        e.songTitle(), e.label(), e.songwriters(), e.periodSpins(), e.extra()))
                .toList();
    }

    private static Map<Column, Integer> columns(List<String> row) {
        Map<Column, Integer> found = new HashMap<>();
        for (int i = 0; i < row.size(); i++) {
            String raw = row.get(i).trim();
            String key = "#".equals(raw) ? "#" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            Column c = HEADERS.get(key);
            if (c != null) {
                found.putIfAbsent(c, i);
            }
        }
        return found;
    }

    private static String cell(List<String> row, Integer index) {
        return index == null || index >= row.size() || row.get(index) == null ? "" : row.get(index).trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
