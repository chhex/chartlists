package ch.chris.chartlists.list;

import ch.chris.chartlists.chart.ParsedChart.ParsedEntry;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ChartListRepository {

    private static final String LIST_SELECT = """
            SELECT L.ID, L.CHART_ID, C.NAME AS CHART_NAME, L.ORIGIN, L.TITLE,
                   L.CHART_DATE, L.SCRAPED_AT,
                   (SELECT count(*) FROM CHART_ENTRY E WHERE E.CHART_LIST_ID = L.ID) AS ENTRY_COUNT
              FROM CHART_LIST L
              LEFT JOIN CHART C ON C.ID = L.CHART_ID
            """;

    private static final RowMapper<ChartList> LIST_MAPPER = (rs, i) -> new ChartList(
            rs.getLong("ID"),
            rs.getObject("CHART_ID", Long.class),
            rs.getString("CHART_NAME"),
            rs.getString("ORIGIN"),
            rs.getString("TITLE"),
            rs.getObject("CHART_DATE", LocalDate.class),
            rs.getObject("SCRAPED_AT", OffsetDateTime.class),
            rs.getInt("ENTRY_COUNT"));

    private static final RowMapper<ChartEntry> ENTRY_MAPPER = (rs, i) -> new ChartEntry(
            rs.getLong("ID"),
            rs.getInt("LIST_POSITION"),
            rs.getObject("CURRENT_RANK", Integer.class),
            rs.getBoolean("TIE"),
            rs.getString("LAST_WEEK_RANK"),
            rs.getString("TWO_WEEKS_AGO_RANK"),
            rs.getString("ARTIST"),
            rs.getString("SONG_TITLE"),
            rs.getString("LABEL"),
            rs.getString("SONGWRITERS"),
            rs.getObject("SPINS_TW", Integer.class),
            rs.getObject("SPINS_LW", Integer.class),
            rs.getObject("SPINS_2W", Integer.class),
            rs.getObject("SPINS_TOTAL", Integer.class),
            rs.getObject("SEARCH_BASIS_ID", Long.class),
            rs.getObject("SKIPPED_AT", OffsetDateTime.class));

    private final JdbcClient jdbc;

    public ChartListRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
            throw new IllegalStateException("Keine ID fuer neue Liste erhalten");
        }
        return id.longValue();
    }

    public void insertEntries(long listId, List<ParsedEntry> entries) {
        for (ParsedEntry e : entries) {
            jdbc.sql("""
                            INSERT INTO CHART_ENTRY (CHART_LIST_ID, LIST_POSITION, CURRENT_RANK, TIE,
                                                     LAST_WEEK_RANK, TWO_WEEKS_AGO_RANK,
                                                     ARTIST, SONG_TITLE, LABEL, SONGWRITERS,
                                                     SPINS_TW, SPINS_LW, SPINS_2W, SPINS_TOTAL)
                            VALUES (:listId, :position, :currentRank, :tie,
                                    :lastWeekRank, :twoWeeksAgoRank,
                                    :artist, :songTitle, :label, :songwriters,
                                    :spinsTw, :spinsLw, :spins2w, :spinsTotal)
                            """)
                    .param("listId", listId)
                    .param("position", e.position())
                    .param("currentRank", e.currentRank())
                    .param("tie", e.tie())
                    .param("lastWeekRank", e.lastWeekRank())
                    .param("twoWeeksAgoRank", e.twoWeeksAgoRank())
                    .param("artist", e.artist())
                    .param("songTitle", e.songTitle())
                    .param("label", e.label())
                    .param("songwriters", e.songwriters())
                    .param("spinsTw", e.spinsTw())
                    .param("spinsLw", e.spinsLw())
                    .param("spins2w", e.spins2w())
                    .param("spinsTotal", e.spinsTotal())
                    .update();
        }
    }

    public List<ChartList> findRecent(int limit) {
        return jdbc.sql(LIST_SELECT + " ORDER BY L.CHART_DATE DESC, L.ID DESC LIMIT :limit")
                .param("limit", limit)
                .query(LIST_MAPPER)
                .list();
    }

    public List<ChartList> findAll() {
        return jdbc.sql(LIST_SELECT + " ORDER BY L.CHART_DATE DESC, C.NAME, L.ID DESC")
                .query(LIST_MAPPER)
                .list();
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
                .query(ENTRY_MAPPER)
                .list();
    }

}
