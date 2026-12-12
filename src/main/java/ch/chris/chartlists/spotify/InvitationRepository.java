package ch.chris.chartlists.spotify;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * One-time invitation links: someone connects their own Spotify account without access to the app.
 * Only the SHA-256 hash of the link token is stored; the link itself is shown once when created.
 */
@Repository
public class InvitationRepository {

    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    public record Invitation(long id, String note, OffsetDateTime createdAt, OffsetDateTime expiresAt,
                             OffsetDateTime usedAt, Long accountId, String accountName) {

        public boolean used() {
            return usedAt != null;
        }

        public boolean expired() {
            return !used() && expiresAt.isBefore(OffsetDateTime.now());
        }

        public boolean valid() {
            return !used() && !expired();
        }

        public String expiresAtDisplay() {
            return DISPLAY.format(expiresAt.atZoneSameInstant(ZURICH));
        }

        public String usedAtDisplay() {
            return usedAt == null ? "–" : DISPLAY.format(usedAt.atZoneSameInstant(ZURICH));
        }
    }

    private static final String SELECT = """
            SELECT I.ID, I.NOTE, I.CREATED_AT, I.EXPIRES_AT, I.USED_AT, I.SPOTIFY_ACCOUNT_ID,
                   COALESCE(A.display_name, A.spotify_user_id) AS ACCOUNT_NAME
              FROM SPOTIFY_INVITATION I
              LEFT JOIN spotify_account A ON A.id = I.SPOTIFY_ACCOUNT_ID
            """;

    private final JdbcClient jdbc;

    public InvitationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    static String hash(String token) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Invitation map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Invitation(rs.getLong("ID"), rs.getString("NOTE"),
                rs.getObject("CREATED_AT", OffsetDateTime.class), rs.getObject("EXPIRES_AT", OffsetDateTime.class),
                rs.getObject("USED_AT", OffsetDateTime.class), rs.getObject("SPOTIFY_ACCOUNT_ID", Long.class),
                rs.getString("ACCOUNT_NAME"));
    }

    public long create(String token, String note, OffsetDateTime expiresAt) {
        return jdbc.sql("""
                        INSERT INTO SPOTIFY_INVITATION (TOKEN_HASH, NOTE, EXPIRES_AT)
                        VALUES (:hash, :note, :expiresAt) RETURNING ID""")
                .param("hash", hash(token))
                .param("note", note)
                .param("expiresAt", expiresAt)
                .query(Long.class)
                .single();
    }

    /** By link token, whatever its state. */
    public Optional<Invitation> findByToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql(SELECT + " WHERE I.TOKEN_HASH = :hash").param("hash", hash(token)).query(this::map).optional();
    }

    public Optional<Invitation> findById(long id) {
        return jdbc.sql(SELECT + " WHERE I.ID = :id").param("id", id).query(this::map).optional();
    }

    /** Newest first; expired and used ones of the last 30 days included for the overview. */
    public List<Invitation> recent() {
        return jdbc.sql(SELECT + " WHERE I.CREATED_AT > now() - INTERVAL '30 days' ORDER BY I.CREATED_AT DESC")
                .query(this::map).list();
    }

    /** Marks as used, only if still unused and not expired. Returns false if someone was faster. */
    public boolean markUsed(long id, long accountId) {
        return jdbc.sql("""
                        UPDATE SPOTIFY_INVITATION SET USED_AT = now(), SPOTIFY_ACCOUNT_ID = :accountId
                         WHERE ID = :id AND USED_AT IS NULL AND EXPIRES_AT > now()""")
                .param("id", id)
                .param("accountId", accountId)
                .update() == 1;
    }

    public void delete(long id) {
        jdbc.sql("DELETE FROM SPOTIFY_INVITATION WHERE ID = :id").param("id", id).update();
    }

    public void deleteAll() {
        jdbc.sql("DELETE FROM SPOTIFY_INVITATION").update();
    }
}
