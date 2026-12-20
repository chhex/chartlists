package ch.chris.chartlists.playlist;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

@Repository
public class PlaylistRepository {

    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Eine Ziel-Playlist (CHART_PLAYLIST) mit dem, was zuletzt geschrieben wurde. */
    public record Target(long id, long chartId, String chartCode, String chartName, String chartUrl,
                         String periodicity, long serviceId, String externalId, boolean isPublic, boolean enabled,
                         Long lastChartListId, String lastTrackIds, Integer trackCount,
                         OffsetDateTime lastWrittenAt, String playlistUrlTemplate,
                         Long accountId, String accountName, Integer maxRank) {

        public String lastWrittenDisplay() {
            return lastWrittenAt == null ? "–" : DISPLAY.format(lastWrittenAt.atZoneSameInstant(ZURICH));
        }

        public String url() {
            return externalId == null || playlistUrlTemplate == null ? null
                    : playlistUrlTemplate.replace("{id}", externalId);
        }
    }

    /** Die aktuelle (neueste) Liste einer Chart. */
    public record CurrentList(long id, String title, LocalDate chartDate, int entryCount) {
    }

    private static final String TARGET_SELECT = """
            SELECT P.ID, P.CHART_ID, C.CODE AS CHART_CODE, C.NAME AS CHART_NAME, C.URL AS CHART_URL, C.PERIODICITY,
                   P.MUSIC_SERVICE_ID, P.EXTERNAL_ID, P.IS_PUBLIC, P.ENABLED, P.LAST_CHART_LIST_ID,
                   P.LAST_TRACK_IDS, P.TRACK_COUNT, P.LAST_WRITTEN_AT, S.PLAYLIST_URL_TEMPLATE,
                   P.SPOTIFY_ACCOUNT_ID, COALESCE(A.display_name, A.spotify_user_id) AS ACCOUNT_NAME, P.MAX_RANK
              FROM CHART_PLAYLIST P
              JOIN CHART C ON C.ID = P.CHART_ID
              JOIN MUSIC_SERVICE S ON S.ID = P.MUSIC_SERVICE_ID
              LEFT JOIN spotify_account A ON A.id = P.SPOTIFY_ACCOUNT_ID
            """;

    /**
     * Entry E lies within the playlist's limit :maxRank. Tied entries share a rank, so ties at the border
     * are included; entries without rank are always included.
     */
    static final String WITHIN_RANK =
            "(CAST(:maxRank AS INTEGER) IS NULL OR E.CURRENT_RANK IS NULL OR E.CURRENT_RANK <= :maxRank)";

    /** List L is released: no embargo or embargo over. */
    static final String RELEASED = "(L.RELEASE_AT IS NULL OR L.RELEASE_AT <= now())";

    private final JdbcClient jdbc;

    public PlaylistRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Target> targets(long serviceId) {
        return jdbc.sql(TARGET_SELECT + " WHERE P.MUSIC_SERVICE_ID = :serviceId ORDER BY C.ID")
                .param("serviceId", serviceId)
                .query(this::mapTarget)
                .list();
    }

    public Optional<Target> target(long chartId, long serviceId) {
        return jdbc.sql(TARGET_SELECT + " WHERE P.CHART_ID = :chartId AND P.MUSIC_SERVICE_ID = :serviceId")
                .param("chartId", chartId)
                .param("serviceId", serviceId)
                .query(this::mapTarget)
                .optional();
    }

    private Target mapTarget(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Target(rs.getLong("ID"), rs.getLong("CHART_ID"), rs.getString("CHART_CODE"),
                rs.getString("CHART_NAME"), rs.getString("CHART_URL"), rs.getString("PERIODICITY"),
                rs.getLong("MUSIC_SERVICE_ID"),
                rs.getString("EXTERNAL_ID"), rs.getBoolean("IS_PUBLIC"), rs.getBoolean("ENABLED"),
                rs.getObject("LAST_CHART_LIST_ID", Long.class), rs.getString("LAST_TRACK_IDS"),
                rs.getObject("TRACK_COUNT", Integer.class), rs.getObject("LAST_WRITTEN_AT", OffsetDateTime.class),
                rs.getString("PLAYLIST_URL_TEMPLATE"),
                rs.getObject("SPOTIFY_ACCOUNT_ID", Long.class), rs.getString("ACCOUNT_NAME"),
                rs.getObject("MAX_RANK", Integer.class));
    }

    /** Chart of a list (null for lists without chart). */
    public Optional<Long> chartIdOfList(long listId) {
        return jdbc.sql("SELECT CHART_ID FROM CHART_LIST WHERE ID = :id AND CHART_ID IS NOT NULL")
                .param("id", listId).query(Long.class).optional();
    }

    /** Charts whose current (newest released) list contains this search basis. */
    public List<Long> chartsWithBasisInCurrentList(long basisId) {
        return jdbc.sql("""
                        SELECT DISTINCT L.CHART_ID
                          FROM CHART_ENTRY E
                          JOIN CHART_LIST L ON L.ID = E.CHART_LIST_ID
                         WHERE E.SEARCH_BASIS_ID = :basisId
                           AND L.ID IN (SELECT DISTINCT ON (CHART_ID) ID FROM CHART_LIST
                                         WHERE CHART_ID IS NOT NULL AND %s
                                         ORDER BY CHART_ID, CHART_DATE DESC, ID DESC)
                         ORDER BY L.CHART_ID
                        """.formatted(RELEASED.replace("L.", "")))
                .param("basisId", basisId).query(Long.class).list();
    }

    public Optional<Target> targetById(long targetId) {
        return jdbc.sql(TARGET_SELECT + " WHERE P.ID = :id").param("id", targetId).query(this::mapTarget).optional();
    }

    /**
     * Newest released list of a chart – an embargoed list (RELEASE_AT in the future) is not shown yet.
     * The entry count only counts entries within maxRank (null = all).
     */
    public Optional<CurrentList> currentList(long chartId, Integer maxRank) {
        return jdbc.sql("""
                        SELECT L.ID, L.TITLE, L.CHART_DATE,
                               (SELECT count(*) FROM CHART_ENTRY E WHERE E.CHART_LIST_ID = L.ID
                                   AND %s) AS ENTRY_COUNT
                          FROM CHART_LIST L
                         WHERE L.CHART_ID = :chartId AND %s
                         ORDER BY L.CHART_DATE DESC, L.ID DESC
                         LIMIT 1
                        """.formatted(WITHIN_RANK, RELEASED))
                .param("chartId", chartId)
                .param("maxRank", maxRank, java.sql.Types.INTEGER)
                .query((rs, i) -> new CurrentList(rs.getLong("ID"), rs.getString("TITLE"),
                        rs.getObject("CHART_DATE", LocalDate.class), rs.getInt("ENTRY_COUNT")))
                .optional();
    }

    /**
     * Track-IDs der gueltigen Matches (AUTO, APPROVED, MANUAL_LINK) einer Liste in Chart-Reihenfolge.
     * Steht derselbe Track zweimal in der Liste, kommt er nur einmal vor. Only entries within maxRank (null = all).
     */
    public List<String> validTrackIds(long listId, long serviceId, Integer maxRank) {
        List<String> ids = jdbc.sql("""
                        SELECT M.EXTERNAL_ID
                          FROM CHART_ENTRY E
                          JOIN SEARCH_MATCH M ON M.SEARCH_BASIS_ID = E.SEARCH_BASIS_ID AND M.MUSIC_SERVICE_ID = :serviceId
                         WHERE E.CHART_LIST_ID = :listId
                           AND M.STATUS IN ('AUTO', 'APPROVED', 'MANUAL_LINK')
                           AND %s
                         ORDER BY E.LIST_POSITION
                        """.formatted(WITHIN_RANK))
                .param("listId", listId)
                .param("maxRank", maxRank, java.sql.Types.INTEGER)
                .param("serviceId", serviceId)
                .query(String.class)
                .list();
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    /**
     * Charts whose newest released list has an embargo that is over, but whose playlist doesn't show that
     * list yet – to be written now (also creates a playlist that doesn't exist yet).
     */
    public List<Long> chartsWithNewlyReleasedList(long serviceId) {
        return jdbc.sql("""
                        SELECT P.CHART_ID
                          FROM CHART_PLAYLIST P
                          JOIN LATERAL (SELECT L.ID, L.RELEASE_AT FROM CHART_LIST L
                                         WHERE L.CHART_ID = P.CHART_ID AND %s
                                         ORDER BY L.CHART_DATE DESC, L.ID DESC LIMIT 1) CUR ON true
                         WHERE P.MUSIC_SERVICE_ID = :serviceId AND P.ENABLED
                           AND CUR.RELEASE_AT IS NOT NULL
                           AND P.LAST_CHART_LIST_ID IS DISTINCT FROM CUR.ID
                         ORDER BY P.CHART_ID
                        """.formatted(RELEASED))
                .param("serviceId", serviceId).query(Long.class).list();
    }

    /** After creating a playlist: remember its ID and the account that owns it. */
    public void setExternalId(long targetId, String externalId, long accountId) {
        jdbc.sql("UPDATE CHART_PLAYLIST SET EXTERNAL_ID = :externalId, SPOTIFY_ACCOUNT_ID = :accountId WHERE ID = :id")
                .param("externalId", externalId)
                .param("accountId", accountId)
                .param("id", targetId)
                .update();
    }

    /**
     * New owner and playlist (null = create on next write). Forgets what was written, so the next run
     * writes in any case.
     */
    public void assign(long targetId, long accountId, String externalIdOrNull) {
        jdbc.sql("""
                        UPDATE CHART_PLAYLIST
                           SET SPOTIFY_ACCOUNT_ID = :accountId, EXTERNAL_ID = :externalId,
                               LAST_CHART_LIST_ID = NULL, LAST_TRACK_IDS = NULL, TRACK_COUNT = NULL,
                               LAST_WRITTEN_AT = NULL
                         WHERE ID = :id
                        """)
                .param("accountId", accountId)
                .param("externalId", externalIdOrNull)
                .param("id", targetId)
                .update();
    }

    public void written(long targetId, long listId, List<String> trackIds) {
        jdbc.sql("""
                        UPDATE CHART_PLAYLIST
                           SET LAST_CHART_LIST_ID = :listId, LAST_TRACK_IDS = :trackIds, TRACK_COUNT = :count,
                               LAST_WRITTEN_AT = now()
                         WHERE ID = :id
                        """)
                .param("listId", listId)
                .param("trackIds", String.join(",", trackIds))
                .param("count", trackIds.size())
                .param("id", targetId)
                .update();
    }
}
