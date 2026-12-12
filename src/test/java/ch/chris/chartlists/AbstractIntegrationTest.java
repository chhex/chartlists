package ch.chris.chartlists;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Basisklasse fuer *IT-Tests: echte Postgres per Testcontainers
 * (Singleton-Container-Pattern wie bei comprarli - einmal starten, von allen
 * IT-Klassen geteilt, Ryuk raeumt beim JVM-Ende auf).
 */
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES;

    /** Same token key for all test contexts (they share one DB): base64 of 32 bytes, test only. */
    public static final String TEST_TOKEN_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    static {
        POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
                .withDatabaseName("chartlists_test")
                .withUsername("test_admin")
                .withPassword("test_admin");
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        // Im Test keine Admin-/App-User-Trennung
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);

        registry.add("app.spotify.token-key", () -> TEST_TOKEN_KEY);
    }

}
