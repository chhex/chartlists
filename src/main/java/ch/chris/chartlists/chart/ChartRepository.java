package ch.chris.chartlists.chart;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class ChartRepository {

    private static final String SELECT = """
            SELECT C.ID, C.CODE, C.NAME, C.URL, C.PARSER, C.MIN_ENTRIES, C.PERIODICITY,
                   C.SITE_ID, S.NAME AS SITE_NAME,
                   (SELECT string_agg(G.NAME, ', ' ORDER BY G.NAME)
                      FROM CHART_MUSIC_GENRE CG
                      JOIN MUSIC_GENRE G ON G.ID = CG.MUSIC_GENRE_ID
                     WHERE CG.CHART_ID = C.ID) AS GENRES
              FROM CHART C
              JOIN SITE S ON S.ID = C.SITE_ID
            """;

    private static final RowMapper<Chart> MAPPER = (rs, i) -> new Chart(
            rs.getLong("ID"),
            rs.getString("CODE"),
            rs.getString("NAME"),
            rs.getString("URL"),
            rs.getString("PARSER"),
            rs.getInt("MIN_ENTRIES"),
            rs.getString("PERIODICITY"),
            rs.getLong("SITE_ID"),
            rs.getString("SITE_NAME"),
            rs.getString("GENRES"));

    private final JdbcClient jdbc;

    public ChartRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Chart> findAll() {
        return jdbc.sql(SELECT + " ORDER BY S.NAME, C.NAME").query(MAPPER).list();
    }

    public List<Chart> findBySite(long siteId) {
        return jdbc.sql(SELECT + " WHERE C.SITE_ID = :siteId ORDER BY C.NAME")
                .param("siteId", siteId)
                .query(MAPPER)
                .list();
    }

    public Optional<Chart> findById(long id) {
        return jdbc.sql(SELECT + " WHERE C.ID = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    public Optional<Chart> findByCode(String code) {
        return jdbc.sql(SELECT + " WHERE C.CODE = :code")
                .param("code", code)
                .query(MAPPER)
                .optional();
    }

}
