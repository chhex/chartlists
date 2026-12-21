package ch.chris.chartlists.list;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class ChartListRepository {

    private static final String LIST_SELECT = """
            SELECT L.ID, L.CHART_ID, C.NAME AS CHART_NAME, C.SITE_ID, S.NAME AS SITE_NAME, L.ORIGIN, L.TITLE,
                   L.CHART_DATE, L.SCRAPED_AT,
                   (SELECT count(*) FROM CHART_ENTRY E WHERE E.CHART_LIST_ID = L.ID) AS ENTRY_COUNT
              FROM CHART_LIST L
              LEFT JOIN CHART C ON C.ID = L.CHART_ID
              LEFT JOIN SITE S ON S.ID = C.SITE_ID
            """;

    private static final RowMapper<ChartList> LIST_MAPPER = (rs, i) -> new ChartList(
            rs.getLong("ID"),
            rs.getObject("CHART_ID", Long.class),
            rs.getString("CHART_NAME"),
            rs.getObject("SITE_ID", Long.class),
            rs.getString("SITE_NAME"),
            rs.getString("ORIGIN"),
            rs.getString("TITLE"),
            rs.getObject("CHART_DATE", LocalDate.class),
            rs.getObject("SCRAPED_AT", OffsetDateTime.class),
            rs.getInt("ENTRY_COUNT"));

    private static final TypeReference<Map<String, Object>> EXTRA_TYPE = new TypeReference<>() {
    };

    private final RowMapper<ChartEntry> entryMapper = (rs, i) -> new ChartEntry(
            rs.getLong("ID"),
            rs.getInt("LIST_POSITION"),
            rs.getObject("CURRENT_RANK", Integer.class),
            rs.getBoolean("TIE"),
            rs.getString("PREVIOUS_PERIOD_RANK"),
            rs.getString("ARTIST"),
            rs.getString("SONG_TITLE"),
            rs.getString("LABEL"),
            rs.getString("SONGWRITERS"),
            rs.getObject("PERIOD_SPINS", Integer.class),
            readExtra(rs.getString("EXTRA")),
            rs.getObject("SEARCH_BASIS_ID", Long.class),
            rs.getObject("SKIPPED_AT", OffsetDateTime.class));

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public ChartListRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    private Map<String, Object> readExtra(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(raw, EXTRA_TYPE);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("EXTRA not readable: " + raw, e);
        }
    }

    private String writeExtra(Map<String, Object> extra) {
        try {
            return json.writeValueAsString(extra == null ? Map.of() : extra);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("EXTRA not writable", e);
        }
    }

    public Optional<Long> findIdByChartAndDate(long chartId, LocalDate chartDate) {
        return jdbc.sql("SELECT ID FROM CHART_LIST WHERE CHART_ID = :chartId AND CHART_DATE = :chartDate")
                .param("chartId", chartId)
                .param("chartDate", chartDate)
                .query(Long.class)
                .optional();
    }

    public long insertScrapedList(long chartId, String title, LocalDate chartDate, String rawHtml) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO CHART_LIST (CHART_ID, ORIGIN, TITLE, CHART_DATE, RAW_HTML)
                        VALUES (:chartId, 'SCRAPE', :title, :chartDate, :rawHtml)
                        """)
                .param("chartId", chartId)
                .param("title", title)
                .param("chartDate", chartDate)
                .param("rawHtml", rawHtml)
                .update(keys, "id");
        Number id = keys.getKey();
        if (id == null) {
            throw new IllegalStateException("No ID received for the new list");
        }
        return id.longValue();
    }

    /** List imported from a file; releaseAt null = released right away. */
    public long insertImportedList(long chartId, String title, LocalDate chartDate, OffsetDateTime releaseAt) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO CHART_LIST (CHART_ID, ORIGIN, TITLE, CHART_DATE, RELEASE_AT)
                        VALUES (:chartId, 'IMPORT', :title, :chartDate, :releaseAt)
                        """)
                .param("chartId", chartId)
                .param("title", title)
                .param("chartDate", chartDate)
                .param("releaseAt", releaseAt)
                .update(keys, "id");
        Number id = keys.getKey();
        if (id == null) {
            throw new IllegalStateException("No ID received for the new list");
        }
        return id.longValue();
    }

    public void insertEntries(long listId, List<ParsedEntry> entries) {
        for (ParsedEntry e : entries) {
            jdbc.sql("""
                            INSERT INTO CHART_ENTRY (CHART_LIST_ID, LIST_POSITION, CURRENT_RANK, TIE, PREVIOUS_PERIOD_RANK,
                                                     ARTIST, SONG_TITLE, LABEL, SONGWRITERS, PERIOD_SPINS, EXTRA)
                            VALUES (:listId, :position, :currentRank, :tie, :previousPeriodRank,
                                    :artist, :songTitle, :label, :songwriters, :periodSpins, CAST(:extra AS JSONB))
                            """)
                    .param("listId", listId)
                    .param("position", e.position())
                    .param("currentRank", e.currentRank())
                    .param("tie", e.tie())
                    .param("previousPeriodRank", e.previousPeriodRank())
                    .param("artist", e.artist())
                    .param("songTitle", e.songTitle())
                    .param("label", e.label())
                    .param("songwriters", e.songwriters())
                    .param("periodSpins", e.periodSpins())
                    .param("extra", writeExtra(e.extra()))
                    .update();
        }
    }

    public List<ChartList> findRecent(int limit) {
        return jdbc.sql(LIST_SELECT + " ORDER BY L.CHART_DATE DESC, L.ID DESC LIMIT :limit")
                .param("limit", limit)
                .query(LIST_MAPPER)
                .list();
    }

    /** Alle Listen der Charts eines Anbieters, neueste zuerst. */
    public List<ChartList> findBySite(long siteId) {
        return jdbc.sql(LIST_SELECT + " WHERE C.SITE_ID = :siteId ORDER BY L.CHART_DATE DESC, C.NAME, L.ID DESC")
                .param("siteId", siteId)
                .query(LIST_MAPPER)
                .list();
    }

    /** Pro Chart die neueste Liste, nach Chart-ID. */
    public Map<Long, ChartList> latestPerChart() {
        Map<Long, ChartList> byChart = new java.util.HashMap<>();
        jdbc.sql("""
                        SELECT * FROM (%s) X
                         WHERE X.ID IN (SELECT DISTINCT ON (CHART_ID) ID FROM CHART_LIST
                                         WHERE CHART_ID IS NOT NULL
                                         ORDER BY CHART_ID, CHART_DATE DESC, ID DESC)
                        """.formatted(LIST_SELECT))
                .query(LIST_MAPPER)
                .list()
                .forEach(l -> byChart.put(l.chartId(), l));
        return byChart;
    }

    public List<ChartList> findAll() {
        return jdbc.sql(LIST_SELECT + " ORDER BY L.CHART_DATE DESC, C.NAME, L.ID DESC")
                .query(LIST_MAPPER)
                .list();
    }

    /** Embargo of a list; empty = released right away. */
    public Optional<OffsetDateTime> releaseAt(long id) {
        List<OffsetDateTime> found = jdbc.sql("SELECT RELEASE_AT FROM CHART_LIST WHERE ID = :id").param("id", id)
                .query((rs, i) -> rs.getObject("RELEASE_AT", OffsetDateTime.class)).list();
        return found.isEmpty() ? Optional.empty() : Optional.ofNullable(found.get(0));
    }

    public Optional<ChartList> findById(long id) {
        return jdbc.sql(LIST_SELECT + " WHERE L.ID = :id")
                .param("id", id)
                .query(LIST_MAPPER)
                .optional();
    }

    /** Loescht die Liste samt Eintraegen (ON DELETE CASCADE). @return true, wenn es sie gab */
    public boolean delete(long id) {
        return jdbc.sql("DELETE FROM CHART_LIST WHERE ID = :id")
                .param("id", id)
                .update() > 0;
    }

    public List<ChartEntry> findEntries(long listId) {
        return jdbc.sql("SELECT * FROM CHART_ENTRY WHERE CHART_LIST_ID = :listId ORDER BY LIST_POSITION")
                .param("listId", listId)
                .query(entryMapper)
                .list();
    }

}
