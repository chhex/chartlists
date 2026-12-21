package ch.chris.chartlists.importer;

import ch.chris.chartlists.FormatSchemas;
import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import ch.chris.chartlists.importer.ChartInputJson.ChartInput;
import ch.chris.chartlists.importer.ListFileReader.ImportException;
import ch.chris.chartlists.list.ChartEntry;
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

        assertThat(in.chart()).isEqualTo("BGT_WEEKLY");
        assertThat(in.chartDate()).isEqualTo(LocalDate.of(2026, 12, 18));
        assertThat(in.releaseAt()).isEqualTo(OffsetDateTime.parse("2026-12-18T08:00:00-06:00"));
        assertThat(in.entries()).extracting(ParsedEntry::currentRank).containsExactly(1, 2, 2);
        assertThat(in.entries()).extracting(ParsedEntry::tie).containsExactly(false, true, true);
        assertThat(in.entries().get(0).previousPeriodRank()).isEqualTo("2");
        assertThat(in.entries().get(0).label()).isEqualTo("Billy Blue");
    }

    @Test
    void minimalFileUsesPositionAsRankAndMarksSharedRanksAsTies() {
        ChartInput in = read("""
                {"format":"chartlists.input/1","entries":[
                  {"artist":"A","title":"a"},{"rank":2,"artist":"B","title":"b"},{"rank":"2","artist":"C","title":"c",
                   "spins":12,"extra":{"weeksOnChart":3,"note":"x"}}]}""");

        assertThat(in.chart()).isNull();
        assertThat(in.chartDate()).isNull();
        assertThat(in.releaseAt()).isNull();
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
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\"}")).hasMessageContaining("\"entries\" is missing");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"entries\":[{\"artist\":\"A\"}]}"))
                .hasMessageContaining("Entry 1: artist or title");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"entries\":[{\"rank\":\"*3\",\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("Entry 1: \"rank\" must be a whole number");
        assertThatThrownBy(() -> read("{\"format\":\"chartlists.input/1\",\"chartDate\":\"18.12.2026\",\"entries\":[{\"artist\":\"A\",\"title\":\"a\"}]}"))
                .hasMessageContaining("\"chartDate\" must look like 2026-12-18");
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

        ObjectNode written = ChartInputJson.write(json, "BGT_WEEKLY", LocalDate.of(2026, 12, 18), null, entries);

        assertThat(FormatSchemas.validate(FormatSchemas.INPUT_1, written)).isEmpty();
        ChartInput back = ChartInputJson.read(json, written.toString().getBytes(StandardCharsets.UTF_8));
        assertThat(back.chart()).isEqualTo("BGT_WEEKLY");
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
                json.readTree("{\"format\":\"chartlists.input/1\",\"entries\":[{\"artist\":\"A\",\"title\":\"a\",\"colour\":\"red\"}]}")))
                .isNotEmpty();
        assertThat(FormatSchemas.validate(FormatSchemas.INPUT_1, json.readTree("{\"format\":\"chartlists.input/1\",\"entries\":[]}")))
                .isNotEmpty();
    }
}
