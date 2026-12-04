package ch.chris.chartlists.match;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class MatchRepository {

    public record SearchBasis(long id, String searchArtist, String searchTitle, LocalDate firstSeen) {
    }

    public record ResultRow(int rank, double score, String externalId, String songTitle, String artists,
                            String album, String releaseDate, String isrc) {
    }

    public record SearchRow(long id, long searchBasisId, String searchTerm, OffsetDateTime searchDate,
                            int resultCount, Double bestScore, String errorMessage, List<ResultRow> results) {
    }

    private final JdbcClient jdbc;

    public MatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Long> musicServiceId(String code) {
        return jdbc.sql("SELECT ID FROM MUSIC_SERVICE WHERE CODE = :code AND ENABLED")
                .param("code", code)
                .query(Long.class)
                .optional();
    }

    public String trackUrlTemplate(long serviceId) {
        return jdbc.sql("SELECT TRACK_URL_TEMPLATE FROM MUSIC_SERVICE WHERE ID = :id")
                .param("id", serviceId)
                .query(String.class)
                .single();
    }

    /**
     * Suchbasen, die (noch) gesucht werden muessen: nie gesucht, oder der letzte Lauf hatte einen Fehler.
     * Mit force alle; mit listId nur die Basen dieser Liste.
     */
    public List<SearchBasis> basesToSearch(long serviceId, Long listId, boolean force) {
        String sql = """
                SELECT B.ID, B.SEARCH_ARTIST, B.SEARCH_TITLE, B.FIRST_SEEN
                  FROM SEARCH_BASIS B
                 WHERE (CAST(:listId AS BIGINT) IS NULL
                        OR B.ID IN (SELECT E.SEARCH_BASIS_ID FROM CHART_ENTRY E WHERE E.CHART_LIST_ID = :listId))
                   AND (:force
                        OR NOT EXISTS (SELECT 1 FROM CHART_ENTRY_SEARCH S
                                        WHERE S.SEARCH_BASIS_ID = B.ID AND S.MUSIC_SERVICE_ID = :serviceId)
                        OR (SELECT S.ERROR_MESSAGE FROM CHART_ENTRY_SEARCH S
                             WHERE S.SEARCH_BASIS_ID = B.ID AND S.MUSIC_SERVICE_ID = :serviceId
                             ORDER BY S.SEARCH_DATE DESC, S.ID DESC LIMIT 1) IS NOT NULL)
                 ORDER BY B.FIRST_SEEN, B.ID
                """;
        return jdbc.sql(sql)
                .param("listId", listId)
                .param("force", force)
                .param("serviceId", serviceId)
                .query((rs, i) -> new SearchBasis(rs.getLong("ID"), rs.getString("SEARCH_ARTIST"),
                        rs.getString("SEARCH_TITLE"), rs.getObject("FIRST_SEEN", LocalDate.class)))
                .list();
    }

    public long insertSearch(long basisId, long serviceId, String term, int resultCount,
                             Double bestScore, String errorMessage) {
        return jdbc.sql("""
                        INSERT INTO CHART_ENTRY_SEARCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, SEARCH_TERM,
                                                        SEARCH_RESULT_COUNT, BEST_MATCH_SCORE, ERROR_MESSAGE)
                        VALUES (:basisId, :serviceId, :term, :count, :best, :error)
                        RETURNING ID
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .param("term", truncate(term, 1000))
                .param("count", resultCount)
                .param("best", bestScore == null ? null : BigDecimal.valueOf(bestScore))
                .param("error", truncate(errorMessage, 1000))
                .query(Long.class)
                .single();
    }

    public void insertResult(long searchId, ResultRow r) {
        jdbc.sql("""
                        INSERT INTO CHART_ENTRY_SEARCH_RESULT (CHART_ENTRY_SEARCH_ID, RANK, SEARCH_SCORE, EXTERNAL_ID,
                                                               SONG_TITLE, ARTISTS, ALBUM, RELEASE_DATE, ISRC)
                        VALUES (:searchId, :rank, :score, :externalId, :title, :artists, :album, :releaseDate, :isrc)
                        """)
                .param("searchId", searchId)
                .param("rank", r.rank())
                .param("score", BigDecimal.valueOf(r.score()))
                .param("externalId", r.externalId())
                .param("title", truncate(r.songTitle(), 500))
                .param("artists", truncate(r.artists(), 1000))
                .param("album", truncate(r.album(), 500))
                .param("releaseDate", truncate(r.releaseDate(), 10))
                .param("isrc", truncate(r.isrc(), 20))
                .update();
    }

    /** Jeweils der juengste Suchlauf pro Suchbasis (fuer einen Dienst) inkl. Treffer. */
    public Map<Long, SearchRow> latestSearches(long serviceId, Collection<Long> basisIds) {
        if (basisIds.isEmpty()) {
            return Map.of();
        }
        List<SearchRow> searches = jdbc.sql("""
                        SELECT DISTINCT ON (S.SEARCH_BASIS_ID)
                               S.ID, S.SEARCH_BASIS_ID, S.SEARCH_TERM, S.SEARCH_DATE, S.SEARCH_RESULT_COUNT,
                               S.BEST_MATCH_SCORE, S.ERROR_MESSAGE
                          FROM CHART_ENTRY_SEARCH S
                         WHERE S.MUSIC_SERVICE_ID = :serviceId AND S.SEARCH_BASIS_ID IN (:basisIds)
                         ORDER BY S.SEARCH_BASIS_ID, S.SEARCH_DATE DESC, S.ID DESC
                        """)
                .param("serviceId", serviceId)
                .param("basisIds", basisIds)
                .query((rs, i) -> new SearchRow(
                        rs.getLong("ID"),
                        rs.getLong("SEARCH_BASIS_ID"),
                        rs.getString("SEARCH_TERM"),
                        rs.getObject("SEARCH_DATE", OffsetDateTime.class),
                        rs.getInt("SEARCH_RESULT_COUNT"),
                        rs.getBigDecimal("BEST_MATCH_SCORE") == null ? null : rs.getBigDecimal("BEST_MATCH_SCORE").doubleValue(),
                        rs.getString("ERROR_MESSAGE"),
                        new ArrayList<>()))
                .list();
        if (searches.isEmpty()) {
            return Map.of();
        }

        Map<Long, SearchRow> bySearchId = new LinkedHashMap<>();
        searches.forEach(s -> bySearchId.put(s.id(), s));
        jdbc.sql("""
                        SELECT CHART_ENTRY_SEARCH_ID, RANK, SEARCH_SCORE, EXTERNAL_ID, SONG_TITLE, ARTISTS,
                               ALBUM, RELEASE_DATE, ISRC
                          FROM CHART_ENTRY_SEARCH_RESULT
                         WHERE CHART_ENTRY_SEARCH_ID IN (:ids)
                         ORDER BY CHART_ENTRY_SEARCH_ID, RANK
                        """)
                .param("ids", bySearchId.keySet())
                .query(rs -> {
                    bySearchId.get(rs.getLong("CHART_ENTRY_SEARCH_ID")).results().add(new ResultRow(
                            rs.getInt("RANK"),
                            rs.getBigDecimal("SEARCH_SCORE").doubleValue(),
                            rs.getString("EXTERNAL_ID"),
                            rs.getString("SONG_TITLE"),
                            rs.getString("ARTISTS"),
                            rs.getString("ALBUM"),
                            rs.getString("RELEASE_DATE"),
                            rs.getString("ISRC")));
                });

        Map<Long, SearchRow> byBasis = new LinkedHashMap<>();
        searches.forEach(s -> byBasis.put(s.searchBasisId(), s));
        return byBasis;
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

}
