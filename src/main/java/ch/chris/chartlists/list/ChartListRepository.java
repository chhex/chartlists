package ch.chris.chartlists.list;

import ch.chris.chartlists.source.ParsedChart.ParsedEntry;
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
            SELECT l.id, l.source_id, s.name AS source_name, l.origin, l.title,
                   l.chart_date, l.scraped_at,
                   (SELECT count(*) FROM list_entry e WHERE e.chart_list_id = l.id) AS entry_count
              FROM chart_list l
              LEFT JOIN source s ON s.id = l.source_id
            """;

    private static final RowMapper<ChartList> LIST_MAPPER = (rs, i) -> new ChartList(
            rs.getLong("id"),
            rs.getObject("source_id", Long.class),
            rs.getString("source_name"),
            rs.getString("origin"),
            rs.getString("title"),
            rs.getObject("chart_date", LocalDate.class),
            rs.getObject("scraped_at", OffsetDateTime.class),
            rs.getInt("entry_count"));

    private static final RowMapper<ListEntry> ENTRY_MAPPER = (rs, i) -> new ListEntry(
            rs.getLong("id"),
            rs.getInt("list_position"),
            rs.getObject("rank_tw", Integer.class),
            rs.getBoolean("tie"),
            rs.getString("rank_lw"),
            rs.getString("rank_2w"),
            rs.getString("artist"),
            rs.getString("title"),
            rs.getString("label"),
            rs.getString("songwriters"),
            rs.getObject("spins_tw", Integer.class),
            rs.getObject("spins_lw", Integer.class),
            rs.getObject("spins_2w", Integer.class),
            rs.getObject("spins_total", Integer.class));

    private final JdbcClient jdbc;

    public ChartListRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Long> findIdBySourceAndDate(long sourceId, LocalDate chartDate) {
        return jdbc.sql("SELECT id FROM chart_list WHERE source_id = :sourceId AND chart_date = :chartDate")
                .param("sourceId", sourceId)
                .param("chartDate", chartDate)
                .query(Long.class)
                .optional();
    }

    public long insertScrapedList(long sourceId, String title, LocalDate chartDate, String rawHtml) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO chart_list (source_id, origin, title, chart_date, raw_html)
                        VALUES (:sourceId, 'SCRAPE', :title, :chartDate, :rawHtml)
                        """)
                .param("sourceId", sourceId)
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
                            INSERT INTO list_entry (chart_list_id, list_position, rank_tw, tie, rank_lw, rank_2w,
                                                    artist, title, label, songwriters,
                                                    spins_tw, spins_lw, spins_2w, spins_total)
                            VALUES (:listId, :position, :rankTw, :tie, :rankLw, :rank2w,
                                    :artist, :title, :label, :songwriters,
                                    :spinsTw, :spinsLw, :spins2w, :spinsTotal)
                            """)
                    .param("listId", listId)
                    .param("position", e.position())
                    .param("rankTw", e.rankTw())
                    .param("tie", e.tie())
                    .param("rankLw", e.rankLw())
                    .param("rank2w", e.rank2w())
                    .param("artist", e.artist())
                    .param("title", e.title())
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
        return jdbc.sql(LIST_SELECT + " ORDER BY l.chart_date DESC, l.id DESC LIMIT :limit")
                .param("limit", limit)
                .query(LIST_MAPPER)
                .list();
    }

    public List<ChartList> findAll() {
        return jdbc.sql(LIST_SELECT + " ORDER BY l.chart_date DESC, s.name, l.id DESC")
                .query(LIST_MAPPER)
                .list();
    }

    public Optional<ChartList> findById(long id) {
        return jdbc.sql(LIST_SELECT + " WHERE l.id = :id")
                .param("id", id)
                .query(LIST_MAPPER)
                .optional();
    }

    /** Loescht die Liste samt Eintraegen (ON DELETE CASCADE). @return true, wenn es sie gab */
    public boolean delete(long id) {
        return jdbc.sql("DELETE FROM chart_list WHERE id = :id")
                .param("id", id)
                .update() > 0;
    }

    public List<ListEntry> findEntries(long listId) {
        return jdbc.sql("SELECT * FROM list_entry WHERE chart_list_id = :listId ORDER BY list_position")
                .param("listId", listId)
                .query(ENTRY_MAPPER)
                .list();
    }

}
