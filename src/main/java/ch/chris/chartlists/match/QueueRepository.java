package ch.chris.chartlists.match;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Approval-Queue: Songs der aktuellen Listen (pro Chart die neueste), deren Match OPEN oder ERROR ist
 * und die nicht "diese Woche nicht" markiert sind. Ein Song erscheint einmal, auch wenn er in
 * mehreren Charts steht. Entries outside a playlist's limit (CHART_PLAYLIST.MAX_RANK) don't need a decision
 * and are left out.
 */
@Repository
public class QueueRepository {

    /** Wo der Song in den aktuellen Listen steht. */
    public record Occurrence(long entryId, long listId, String chartName, Integer rank, boolean tie) {
        public String rankDisplay() {
            return rank == null ? "" : (tie ? "*" : "") + rank;
        }
    }

    public record QueueItem(long basisId, String searchArtist, String searchTitle, boolean corrected,
                            List<Occurrence> occurrences) {
    }

    /** Pro Chart die neueste Liste. */
    private static final String CURRENT_LISTS = """
            SELECT DISTINCT ON (CHART_ID) ID FROM CHART_LIST
             WHERE CHART_ID IS NOT NULL
             ORDER BY CHART_ID, CHART_DATE DESC, ID DESC
            """;

    private final JdbcClient jdbc;

    public QueueRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<QueueItem> queue(long serviceId) {
        Map<Long, QueueItem> byBasis = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT B.ID AS BASIS_ID, B.SEARCH_ARTIST, B.SEARCH_TITLE, B.CORRECTED,
                               E.ID AS ENTRY_ID, L.ID AS LIST_ID, C.NAME AS CHART_NAME, E.CURRENT_RANK, E.TIE
                          FROM SEARCH_MATCH M
                          JOIN SEARCH_BASIS B ON B.ID = M.SEARCH_BASIS_ID
                          JOIN CHART_ENTRY E ON E.SEARCH_BASIS_ID = B.ID
                          JOIN CHART_LIST L ON L.ID = E.CHART_LIST_ID
                          JOIN CHART C ON C.ID = L.CHART_ID
                          LEFT JOIN CHART_PLAYLIST P ON P.CHART_ID = C.ID AND P.MUSIC_SERVICE_ID = :serviceId
                         WHERE M.MUSIC_SERVICE_ID = :serviceId
                           AND (P.MAX_RANK IS NULL OR E.CURRENT_RANK IS NULL OR E.CURRENT_RANK <= P.MAX_RANK)
                           AND M.STATUS IN ('OPEN', 'ERROR')
                           AND E.SKIPPED_AT IS NULL
                           AND L.ID IN (%s)
                         ORDER BY B.FIRST_SEEN DESC, B.ID, C.NAME
                        """.formatted(CURRENT_LISTS))
                .param("serviceId", serviceId)
                .query(rs -> {
                    long basisId = rs.getLong("BASIS_ID");
                    QueueItem item = byBasis.get(basisId);
                    if (item == null) {
                        item = new QueueItem(basisId, rs.getString("SEARCH_ARTIST"), rs.getString("SEARCH_TITLE"),
                                rs.getBoolean("CORRECTED"), new ArrayList<>());
                        byBasis.put(basisId, item);
                    }
                    item.occurrences().add(new Occurrence(rs.getLong("ENTRY_ID"), rs.getLong("LIST_ID"),
                            rs.getString("CHART_NAME"), rs.getObject("CURRENT_RANK", Integer.class),
                            rs.getBoolean("TIE")));
                });
        return new ArrayList<>(byBasis.values());
    }

    public int count(long serviceId) {
        return queue(serviceId).size();
    }

    /** "Diese Woche nicht": alle noch nicht markierten Eintraege der Basis in den aktuellen Listen. */
    public int skip(long basisId) {
        return jdbc.sql("""
                        UPDATE CHART_ENTRY SET SKIPPED_AT = now()
                         WHERE SEARCH_BASIS_ID = :basisId AND SKIPPED_AT IS NULL
                           AND CHART_LIST_ID IN (%s)
                        """.formatted(CURRENT_LISTS))
                .param("basisId", basisId)
                .update();
    }

    /** Markierung "diese Woche nicht" aufheben - der Song erscheint wieder in der Queue. */
    public void unskip(long entryId) {
        jdbc.sql("UPDATE CHART_ENTRY SET SKIPPED_AT = NULL WHERE ID = :id")
                .param("id", entryId)
                .update();
    }
}
