package ch.chris.chartlists.chart;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class SiteRepository {

    private static final RowMapper<Site> MAPPER =
            (rs, i) -> new Site(rs.getLong("ID"), rs.getString("NAME"), rs.getString("URL"));

    private final JdbcClient jdbc;

    public SiteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Alle Anbieter mit mindestens einer Chart, alphabetisch. */
    public List<Site> findWithCharts() {
        return jdbc.sql("""
                        SELECT S.ID, S.NAME, S.URL FROM SITE S
                         WHERE EXISTS (SELECT 1 FROM CHART C WHERE C.SITE_ID = S.ID)
                         ORDER BY S.NAME
                        """)
                .query(MAPPER)
                .list();
    }

    public Optional<Site> findById(long id) {
        return jdbc.sql("SELECT ID, NAME, URL FROM SITE WHERE ID = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }
}
