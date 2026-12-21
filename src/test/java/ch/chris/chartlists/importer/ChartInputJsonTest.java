package ch.chris.chartlists.importer;

import ch.chris.chartlists.FormatSchemas;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.importer.ChartInputJson.ChartInput;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import ch.chris.chartlists.chart.Chart;
import ch.chris.chartlists.list.ChartEntry;
import ch.chris.chartlists.list.ChartList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChartInputJsonTest {

    private final ObjectMapper json = new ObjectMapper();

    private ChartInput read(String text) {
        return ChartInputJson.read(json, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsTheSchemaExample() throws Exception {
        JsonNode schema = json.readTree(Files.readString(Path.of("docs", "formats", FormatSchemas.INPUT_1)));
        ChartInput in = ChartInputJson.read(json, json.writeValueAsBytes(schema.get("examples").get(0)));

        assertThat(in.chart().code()).isEqualTo("BGT_WEEKLY");
        assertThat(in.chart().periodicity()).isEqualTo("WEEKLY");
        assertThat(in.chart().sourceName()).isEqualTo("Bluegrass Today");
        assertThat(in.chart().genres()).containsExactly("Bluegrass");
        assertThat(in.edition().chartDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(in.edition().releaseAt()).isEqualTo(OffsetDateTime.parse("2026-12-18T08:00:00-06:00"));
        assertThat(in.edition().title()).isNull();
        assertThat(in.instruction().mode()).isEqualTo(ChartInputJson.Mode.AUTO);
        assertThat(in.instruction().createChart()).isNull();
        assertThat(in.entries()).extracting(ParsedEntry::currentRank).containsExactly(1, 2, 2);
        assertThat(in.entries()).extracting(ParsedEntry::tie).containsExactly(false, true, true);
        assertThat(in.entries().get(0).previousPeriodRank()).isEqualTo("2");
        assertThat(in.entries().get(0).label()).isEqualTo("Billy Blue");
    }

    @Test
    void minimalFileUsesPositionAsRankAndMarksSharedRanksAsTies() {
        ChartInput in = read("""
                {"format":"chartlists.input/1","chart":{"code":"X"},"entries":[
                  {"artist":"A","title":"a"},{"rank":2,"artist":"B","title":"b"},{"rank":"2","artist":"C","title":"c",
                   "spins":12,"extra":{"weeksOnChart":3,"note":"x"}}]}""");

        assertThat(in.chart().code()).isEqualTo("X");
        assertThat(in.chart().name()).isNull();
        assertThat(in.edition().chartDate()).isNull();
        assertThat(in.edition().releaseAt()).isNull();
        assertThat(in.instruction().mode()).isNull();
        assertThat(in.entries()).extracting(ParsedEntry::currentRank).containsExactly(1, 2, 2);
        assertThat(in.entries()).extracting(ParsedEntry::tie).containsExactly(false, true, true);
        assertThat(in.entries()).extracting(ParsedEntry::position).containsExactly(1, 2, 3);
        assertThat(in.entries().get(2).periodSpins()).isEqualTo(12);
        assertThat(in.entries().get(2).extra()).containsEntry("weeksOnChart", 3).containsEntry("note", "x");
    }

    @Test
    void clearErrors() {
        assertThatThrownBy(() -> read("{\"format\":\"other/2\",\"entries\":[]}")).isInstanceOf(ImportException.class)
                .hasMessageContaining("Unsupported format \"other/2\"");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"}}")).hasMessageContaining("\"entries\" is missing");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("\"chart\" is missing");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\",\"periodicity\":\"DAILY\"},\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("\"chart.periodicity\" must be one of");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"import\":{\"mode\":\"MERGE\"},\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("\"import.mode\" must be NEW, REPLACE or AUTO");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"entries\":[{\"artist\":\"A\"}]}"))
                .hasMessageContaining("Entry 1: artist or title");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"entries\":[{\"rank\":\"*3\",\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("Entry 1: \"rank\" must be a whole number");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"edition\":{\"chartDate\":\"18.12.2026\"},\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("\"edition.chartDate\" must look like 2026-12-18");
        assertThatThrownBy(() -> read("{not json")).hasMessageContaining("could not be read");
    }

    @Test
    void detectsJson() {
        assertThat(ChartInputJson.looksLikeJson("  \n{\"format\"".getBytes(StandardCharsets.UTF_8))).isTrue();
        assertThat(ChartInputJson.looksLikeJson("\uFEFF{}".getBytes(StandardCharsets.UTF_8))).isTrue();
        assertThat(ChartInputJson.looksLikeJson("Rank,Artist".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThat(ChartInputJson.looksLikeJson("PK..".getBytes(StandardCharsets.UTF_8))).isFalse();
    }

    @Test
    void writtenListMatchesTheSchemaAndReadsBackTheSame() {
        List<ChartEntry> entries = List.of(
                new ChartEntry(1, 1, 1, false, "3", "Authentic Unlimited", "City Of Angels", "Billy Blue", "J. Doe",
                        210, Map.of("twoWeeksAgoRank", "4", "weeksOnChart", 7), 11L, null),
                new ChartEntry(2, 2, 2, true, "NEW", "Tim Stafford", "Typhoon", null, null, null, Map.of(), 12L, null),
                new ChartEntry(3, 3, 2, true, null, "Della Mae", "Some Song", null, null, null, Map.of(), 13L, null));

        Chart chart = new Chart(1, "BGT_WEEKLY", "Bluegrass Today Weekly", "https://bluegrasstoday.com/charts/",
                "BGT_CHART", 10, "WEEKLY", 1, "Bluegrass Today", "Americana, Bluegrass");
        ChartList list = new ChartList(7, 1L, "Bluegrass Today Weekly", 1L, "Bluegrass Today", "SCRAPE",
                "Bluegrass Today Weekly – 18.12.2026", LocalDate.of(2026, 12, 18),
                OffsetDateTime.parse("2026-12-19T09:15:02+01:00"), 3);

        ObjectNode written = ChartInputJson.write(json, chart, list,
                OffsetDateTime.parse("2026-12-18T08:00:00-06:00"), entries);

        assertThat(FormatSchemas.validate(FormatSchemas.INPUT_1, written)).isEmpty();
        ChartInput back = ChartInputJson.read(json, written.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(back.chart()).isEqualTo(new ChartInputJson.ChartInfo("BGT_WEEKLY", "Bluegrass Today Weekly", "WEEKLY",
                "Bluegrass Today", "https://bluegrasstoday.com/charts/", List.of("Americana", "Bluegrass")));
        assertThat(back.edition().title()).isEqualTo("Bluegrass Today Weekly – 18.12.2026");
        assertThat(back.edition().origin()).isEqualTo("SCRAPE");
        assertThat(back.edition().releaseAt()).isEqualTo(OffsetDateTime.parse("2026-12-18T08:00:00-06:00"));
        assertThat(back.instruction().mode()).isNull();
        assertThat(written.has("import")).isFalse();
        assertThat(back.entries()).hasSize(3);
        ParsedEntry first = back.entries().get(0);
        assertThat(first.currentRank()).isEqualTo(1);
        assertThat(first.previousPeriodRank()).isEqualTo("3");
        assertThat(first.label()).isEqualTo("Billy Blue");
        assertThat(first.songwriters()).isEqualTo("J. Doe");
        assertThat(first.periodSpins()).isEqualTo(210);
        assertThat(first.extra()).containsEntry("twoWeeksAgoRank", "4").containsEntry("weeksOnChart", 7);
        assertThat(back.entries()).extracting(ParsedEntry::tie).containsExactly(false, true, true);
    }

    @Test
    void schemaRejectsWhatTheFormatDoesNotAllow() throws Exception {
        assertThat(FormatSchemas.validate(FormatSchemas.INPUT_1,
                json.readTree("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"entries\":[{\"artist\":\"A\",\"title\":\"a\",\"colour\":\"red\"}]}")))
                .isNotEmpty();
        assertThat(FormatSchemas.validate(FormatSchemas.INPUT_1, json.readTree("{\"format\":\"chartlists.input/1\",\"chart\":{\"code\":\"X\"},\"entries\":[]}")))
                .isNotEmpty();
    }
}
