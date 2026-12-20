package ch.chris.chartlists.importer;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ListFileReaderTest {

    private static List<ParsedEntry> csv(String text) {
        return ListFileReader.read("list.csv", text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsSpreadsheetWithTitleRowsAndNumericRanks() throws IOException {
        byte[] xlsx;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = wb.createSheet("Chart");
            sheet.createRow(0).createCell(0).setCellValue("Bluegrass Today Weekly Airplay Chart – Embargoed");
            var header = sheet.createRow(2);
            String[] h = {"LW", "TW", "Artist", "Song Title", "Label"};
            for (int i = 0; i < h.length; i++) {
                header.createCell(i).setCellValue(h[i]);
            }
            Object[][] rows = {
                    {2.0, 1.0, "Authentic Unlimited", "City Of Angels", "Billy Blue"},
                    {"NEW", 2.0, "Tim Stafford", "Typhoon", "Mountain Home"},
            };
            for (int r = 0; r < rows.length; r++) {
                var row = sheet.createRow(3 + r);
                for (int c = 0; c < rows[r].length; c++) {
                    if (rows[r][c] instanceof Double d) {
                        row.createCell(c).setCellValue(d);
                    } else {
                        row.createCell(c).setCellValue((String) rows[r][c]);
                    }
                }
            }
            wb.write(out);
            xlsx = out.toByteArray();
        }

        List<ParsedEntry> entries = ListFileReader.read("chart.xlsx", xlsx);

        assertThat(entries).hasSize(2);
        ParsedEntry first = entries.get(0);
        assertThat(first.position()).isEqualTo(1);
        assertThat(first.currentRank()).isEqualTo(1);
        assertThat(first.previousPeriodRank()).isEqualTo("2");
        assertThat(first.artist()).isEqualTo("Authentic Unlimited");
        assertThat(first.songTitle()).isEqualTo("City Of Angels");
        assertThat(first.label()).isEqualTo("Billy Blue");
        assertThat(entries.get(1).previousPeriodRank()).isEqualTo("NEW");
    }

    @Test
    void csvWithSemicolonsQuotesAndMarkedTies() {
        List<ParsedEntry> entries = csv("""
                Rank;Artist;Title
                1;"Doe, John";"Song ""One""\"
                *2;Jane;Two
                *2;Jim;Three
                4;Joe;Four
                """);

        assertThat(entries).extracting(ParsedEntry::artist).containsExactly("Doe, John", "Jane", "Jim", "Joe");
        assertThat(entries.get(0).songTitle()).isEqualTo("Song \"One\"");
        assertThat(entries).extracting(ParsedEntry::currentRank).containsExactly(1, 2, 2, 4);
        assertThat(entries).extracting(ParsedEntry::tie).containsExactly(false, true, true, false);
    }

    @Test
    void sameRankTwiceIsATieEvenIfNotMarked() {
        List<ParsedEntry> entries = csv("Pos,Artist,Song\n1,A,a\n2,B,b\n2,C,c\n");

        assertThat(entries).extracting(ParsedEntry::tie).containsExactly(false, true, true);
    }

    @Test
    void withoutRankColumnRowOrderIsTheRankAndEmptyRowsAreSkipped() {
        List<ParsedEntry> entries = csv("Artist,Title\nA,a\n,\nB,b\n");

        assertThat(entries).extracting(ParsedEntry::currentRank).containsExactly(1, 2);
        assertThat(entries).extracting(ParsedEntry::position).containsExactly(1, 2);
    }

    @Test
    void clearErrors() {
        assertThatThrownBy(() -> csv("Name,Song\nA,a\n")).isInstanceOf(ImportException.class)
                .hasMessageContaining("No header row");
        assertThatThrownBy(() -> csv("Rank,Artist,Title\nx,A,a\n")).hasMessageContaining("Row 2: rank \"x\"");
        assertThatThrownBy(() -> csv("Artist,Title\nA,\n")).hasMessageContaining("Row 2: artist or title");
        assertThatThrownBy(() -> csv("Artist,Title\n")).hasMessageContaining("no songs");
        assertThatThrownBy(() -> ListFileReader.read("x.xlsx", "PKnot really".getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("could not be read");
    }

    @Test
    void defaultsAreNextFriday8amCentral() {
        ZoneId chicago = ZoneId.of("America/Chicago");
        // Monday 21.12.2026 → Friday 25.12.2026
        var d = ListImportService.defaults("WEEKLY", ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, chicago));
        assertThat(d.releaseDate()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(d.chartDate()).isEqualTo(d.releaseDate());
        // Friday after 8:00 → next Friday
        d = ListImportService.defaults("WEEKLY", ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, chicago));
        assertThat(d.releaseDate()).isEqualTo(LocalDate.of(2027, 1, 1));
        // Monthly: chart date is the 1st of the month before the release
        d = ListImportService.defaults("MONTHLY", ZonedDateTime.of(2026, 12, 28, 9, 0, 0, 0, chicago));
        assertThat(d.releaseDate().getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
        assertThat(d.chartDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    }
}
