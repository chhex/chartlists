package ch.chris.chartlists.match;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Verknuepft CHART_ENTRYs ohne SEARCH_BASIS mit ihrer Suchbasis (anlegen, falls neu).
 * Idempotent: laeuft nach jedem Scrape und vor jedem Matching.
 */
@Service
public class SearchBasisLinker {

    /** searchArtist: vollerer Name aus der Quelle (EXTRA), falls der angezeigte gekuerzt ist - sonst null. */
    private record Unlinked(long entryId, String artist, String songTitle, LocalDate chartDate, String searchArtist) {
    }

    private final JdbcClient jdbc;

    public SearchBasisLinker(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return Anzahl neu verknuepfter Eintraege */
    @Transactional
    public int linkUnlinkedEntries() {
        List<Unlinked> unlinked = jdbc.sql("""
                        SELECT E.ID, E.ARTIST, E.SONG_TITLE, L.CHART_DATE, E.EXTRA ->> 'searchArtist' AS SEARCH_ARTIST
                          FROM CHART_ENTRY E
                          JOIN CHART_LIST L ON L.ID = E.CHART_LIST_ID
                         WHERE E.SEARCH_BASIS_ID IS NULL
                         ORDER BY L.CHART_DATE, E.ID
                        """)
                .query((rs, i) -> new Unlinked(rs.getLong("ID"), rs.getString("ARTIST"),
                        rs.getString("SONG_TITLE"), rs.getObject("CHART_DATE", LocalDate.class),
                        rs.getString("SEARCH_ARTIST")))
                .list();

        for (Unlinked u : unlinked) {
            long basisId = upsertBasis(u);
            jdbc.sql("UPDATE CHART_ENTRY SET SEARCH_BASIS_ID = :basisId WHERE ID = :entryId")
                    .param("basisId", basisId)
                    .param("entryId", u.entryId())
                    .update();
        }
        return unlinked.size();
    }

    /**
     * Legt die Basis an oder liefert die bestehende; FIRST_SEEN bleibt das frueheste Datum.
     * Suchbegriffe einer bestehenden Basis bleiben unangetastet (evtl. von Hand korrigiert).
     */
    private long upsertBasis(Unlinked u) {
        return jdbc.sql("""
                        INSERT INTO SEARCH_BASIS (KEY_ARTIST, KEY_TITLE, SEARCH_ARTIST, SEARCH_TITLE, FIRST_SEEN)
                        VALUES (:keyArtist, :keyTitle, :searchArtist, :searchTitle, :firstSeen)
                        ON CONFLICT (KEY_ARTIST, KEY_TITLE) DO UPDATE
                           SET FIRST_SEEN = LEAST(SEARCH_BASIS.FIRST_SEEN, EXCLUDED.FIRST_SEEN)
                        RETURNING ID
                        """)
                .param("keyArtist", Normalizer.keyArtist(u.artist()))
                .param("keyTitle", Normalizer.keyTitle(u.songTitle()))
                // Suchbegriff (nicht Schluessel!) aus dem volleren Namen, wenn die Quelle einen liefert
                .param("searchArtist", Normalizer.searchArtist(u.searchArtist() != null ? u.searchArtist() : u.artist()))
                .param("searchTitle", Normalizer.searchTitle(u.songTitle()))
                .param("firstSeen", u.chartDate())
                .query(Long.class)
                .single();
    }

}
