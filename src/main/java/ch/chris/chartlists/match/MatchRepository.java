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

    /** id = CHART_ENTRY_SEARCH_RESULT.ID, null solange nicht gespeichert. */
    public record ResultRow(Long id, int rank, double score, String externalId, String songTitle, String artists,
                            String album, String releaseDate, String isrc) {
    }

    public record SearchRow(long id, long searchBasisId, String searchTerm, OffsetDateTime searchDate,
                            int resultCount, Double bestScore, String errorMessage, List<ResultRow> results) {
    }

    /** Status eines {@code SEARCH_MATCH}. Gueltig (in Playlist) sind AUTO, APPROVED, MANUAL_LINK. */
    public enum MatchStatus {
        AUTO, APPROVED, MANUAL_LINK, OPEN, ERROR;

        public boolean valid() {
            return this == AUTO || this == APPROVED || this == MANUAL_LINK;
        }
    }

    public record MatchRow(long searchBasisId, MatchStatus status, String externalId, OffsetDateTime statusAt,
                           String searchArtist, String searchTitle) {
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
     * Suchbasen, die (noch) gesucht werden muessen: noch kein SEARCH_MATCH (nie gesucht) oder Status ERROR.
     * Mit force alle; mit listId nur die Basen dieser Liste.
     */
    public List<SearchBasis> basesToSearch(long serviceId, Long listId, boolean force) {
        String sql = """
                SELECT B.ID, B.SEARCH_ARTIST, B.SEARCH_TITLE, B.FIRST_SEEN
                  FROM SEARCH_BASIS B
                  LEFT JOIN SEARCH_MATCH M ON M.SEARCH_BASIS_ID = B.ID AND M.MUSIC_SERVICE_ID = :serviceId
                 WHERE (CAST(:listId AS BIGINT) IS NULL
                        OR B.ID IN (SELECT E.SEARCH_BASIS_ID FROM CHART_ENTRY E WHERE E.CHART_LIST_ID = :listId))
                   AND (:force OR M.ID IS NULL OR M.STATUS = 'ERROR')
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

    public long insertResult(long searchId, ResultRow r) {
        return jdbc.sql("""
                        INSERT INTO CHART_ENTRY_SEARCH_RESULT (CHART_ENTRY_SEARCH_ID, RANK, SEARCH_SCORE, EXTERNAL_ID,
                                                               SONG_TITLE, ARTISTS, ALBUM, RELEASE_DATE, ISRC)
                        VALUES (:searchId, :rank, :score, :externalId, :title, :artists, :album, :releaseDate, :isrc)
                        RETURNING ID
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
                .query(Long.class)
                .single();
    }

    // ---- SEARCH_MATCH: Regeln nach einer Suche ------------------------------------------------
    // Von Hand Entschiedenes (APPROVED, MANUAL_LINK) wird vom Matcher nie veraendert.

    /** Sicherer Treffer: neu AUTO; ueberschreibt OPEN, ERROR und AUTO. */
    public void matchAuto(long basisId, long serviceId, String externalId, long resultId) {
        jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS, EXTERNAL_ID,
                                                  CHART_ENTRY_SEARCH_RESULT_ID)
                        VALUES (:basisId, :serviceId, 'AUTO', :externalId, :resultId)
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO UPDATE
                           SET STATUS = 'AUTO', EXTERNAL_ID = EXCLUDED.EXTERNAL_ID,
                               CHART_ENTRY_SEARCH_RESULT_ID = EXCLUDED.CHART_ENTRY_SEARCH_RESULT_ID, STATUS_AT = now()
                         WHERE SEARCH_MATCH.STATUS IN ('OPEN', 'ERROR', 'AUTO')
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .param("externalId", externalId)
                .param("resultId", resultId)
                .update();
    }

    /** Kein sicherer Treffer: neu OPEN; ueberschreibt nur ERROR (ein AUTO bleibt). */
    public void matchOpen(long basisId, long serviceId) {
        jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS)
                        VALUES (:basisId, :serviceId, 'OPEN')
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO UPDATE
                           SET STATUS = 'OPEN', STATUS_AT = now()
                         WHERE SEARCH_MATCH.STATUS = 'ERROR'
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .update();
    }

    /** Suche fehlgeschlagen: ERROR nur, wenn es noch keinen Match gibt. */
    public void matchError(long basisId, long serviceId) {
        jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS)
                        VALUES (:basisId, :serviceId, 'ERROR')
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO NOTHING
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .update();
    }

    // ---- SEARCH_MATCH: Entscheide von Hand --------------------------------------------------

    /**
     * Kandidat bestaetigen. Der Treffer muss aus einer Suche dieser Basis im selben Dienst stammen.
     * @return false, wenn der Treffer nicht zur Basis gehoert
     */
    public boolean approve(long basisId, long serviceId, long resultId) {
        return jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS, EXTERNAL_ID,
                                                  CHART_ENTRY_SEARCH_RESULT_ID)
                        SELECT S.SEARCH_BASIS_ID, S.MUSIC_SERVICE_ID, 'APPROVED', R.EXTERNAL_ID, R.ID
                          FROM CHART_ENTRY_SEARCH_RESULT R
                          JOIN CHART_ENTRY_SEARCH S ON S.ID = R.CHART_ENTRY_SEARCH_ID
                         WHERE R.ID = :resultId AND S.SEARCH_BASIS_ID = :basisId AND S.MUSIC_SERVICE_ID = :serviceId
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO UPDATE
                           SET STATUS = 'APPROVED', EXTERNAL_ID = EXCLUDED.EXTERNAL_ID,
                               CHART_ENTRY_SEARCH_RESULT_ID = EXCLUDED.CHART_ENTRY_SEARCH_RESULT_ID, STATUS_AT = now()
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .param("resultId", resultId)
                .update() == 1;
    }

    /** Eingefuegter Link; die Track-ID ist bereits aus dem Link gelesen. */
    public void manualLink(long basisId, long serviceId, String externalId) {
        jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS, EXTERNAL_ID)
                        VALUES (:basisId, :serviceId, 'MANUAL_LINK', :externalId)
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO UPDATE
                           SET STATUS = 'MANUAL_LINK', EXTERNAL_ID = EXCLUDED.EXTERNAL_ID,
                               CHART_ENTRY_SEARCH_RESULT_ID = NULL, STATUS_AT = now()
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .param("externalId", externalId)
                .update();
    }

    /** Zuruecksetzen: der Song wartet wieder in der Queue (OPEN), egal welcher Status vorher. */
    public void reset(long basisId, long serviceId) {
        jdbc.sql("""
                        INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS)
                        VALUES (:basisId, :serviceId, 'OPEN')
                        ON CONFLICT (SEARCH_BASIS_ID, MUSIC_SERVICE_ID) DO UPDATE
                           SET STATUS = 'OPEN', EXTERNAL_ID = NULL, CHART_ENTRY_SEARCH_RESULT_ID = NULL,
                               STATUS_AT = now()
                        """)
                .param("basisId", basisId)
                .param("serviceId", serviceId)
                .update();
    }

    // ---- SEARCH_BASIS -------------------------------------------------------------------------

    public Optional<SearchBasis> basis(long basisId) {
        return jdbc.sql("SELECT ID, SEARCH_ARTIST, SEARCH_TITLE, FIRST_SEEN FROM SEARCH_BASIS WHERE ID = :id")
                .param("id", basisId)
                .query((rs, i) -> new SearchBasis(rs.getLong("ID"), rs.getString("SEARCH_ARTIST"),
                        rs.getString("SEARCH_TITLE"), rs.getObject("FIRST_SEEN", LocalDate.class)))
                .optional();
    }

    /** Suchbegriffe von Hand korrigieren. Der Schluessel (KEY_*) bleibt unveraendert. */
    public void correct(long basisId, String artist, String title) {
        jdbc.sql("""
                        UPDATE SEARCH_BASIS SET SEARCH_ARTIST = :artist, SEARCH_TITLE = :title, CORRECTED = true
                         WHERE ID = :id
                        """)
                .param("artist", truncate(artist, 500))
                .param("title", truncate(title, 500))
                .param("id", basisId)
                .update();
    }

    public Map<Long, MatchRow> matches(long serviceId, Collection<Long> basisIds) {
        if (basisIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, MatchRow> byBasis = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT M.SEARCH_BASIS_ID, M.STATUS, M.EXTERNAL_ID, M.STATUS_AT, B.SEARCH_ARTIST, B.SEARCH_TITLE
                          FROM SEARCH_MATCH M
                          JOIN SEARCH_BASIS B ON B.ID = M.SEARCH_BASIS_ID
                         WHERE M.MUSIC_SERVICE_ID = :serviceId AND M.SEARCH_BASIS_ID IN (:basisIds)
                        """)
                .param("serviceId", serviceId)
                .param("basisIds", basisIds)
                .query((rs, i) -> new MatchRow(rs.getLong("SEARCH_BASIS_ID"),
                        MatchStatus.valueOf(rs.getString("STATUS")), rs.getString("EXTERNAL_ID"),
                        rs.getObject("STATUS_AT", OffsetDateTime.class),
                        rs.getString("SEARCH_ARTIST"), rs.getString("SEARCH_TITLE")))
                .list()
                .forEach(m -> byBasis.put(m.searchBasisId(), m));
        return byBasis;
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
                        SELECT ID, CHART_ENTRY_SEARCH_ID, RANK, SEARCH_SCORE, EXTERNAL_ID, SONG_TITLE, ARTISTS,
                               ALBUM, RELEASE_DATE, ISRC
                          FROM CHART_ENTRY_SEARCH_RESULT
                         WHERE CHART_ENTRY_SEARCH_ID IN (:ids)
                         ORDER BY CHART_ENTRY_SEARCH_ID, RANK
                        """)
                .param("ids", bySearchId.keySet())
                .query(rs -> {
                    bySearchId.get(rs.getLong("CHART_ENTRY_SEARCH_ID")).results().add(new ResultRow(
                            rs.getLong("ID"),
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
