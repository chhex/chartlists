package ch.chris.chartlists.source;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class SourceRepository {

    private static final String COLUMNS = "id, code, name, url, parser, min_entries";

    private final JdbcClient jdbc;

    public SourceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Source> findAll() {
        return jdbc.sql("SELECT " + COLUMNS + " FROM source ORDER BY name")
                .query(Source.class)
                .list();
    }

    public Optional<Source> findByCode(String code) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM source WHERE code = :code")
                .param("code", code)
                .query(Source.class)
                .optional();
    }

}
