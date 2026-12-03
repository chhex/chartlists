package ch.chris.chartlists.spotify;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
public class SpotifyAccountRepository {

    private static final RowMapper<SpotifyAccount> MAPPER = (rs, i) -> new SpotifyAccount(
            rs.getString("spotify_user_id"),
            rs.getString("display_name"),
            rs.getString("scopes"),
            rs.getString("refresh_token"),
            rs.getString("access_token"),
            rs.getObject("access_expires_at", OffsetDateTime.class),
            rs.getObject("connected_at", OffsetDateTime.class));

    private final JdbcClient jdbc;

    public SpotifyAccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SpotifyAccount> find() {
        return jdbc.sql("SELECT * FROM spotify_account WHERE id = 1").query(MAPPER).optional();
    }

    /** Neu verbinden: ersetzt das Konto vollstaendig und setzt connected_at neu. */
    public void save(String userId, String displayName, String scopes,
                     String refreshToken, String accessToken, OffsetDateTime accessExpiresAt) {
        jdbc.sql("""
                        INSERT INTO spotify_account (id, spotify_user_id, display_name, scopes,
                                                     refresh_token, access_token, access_expires_at,
                                                     connected_at, updated_at)
                        VALUES (1, :userId, :displayName, :scopes, :refreshToken, :accessToken, :expiresAt, now(), now())
                        ON CONFLICT (id) DO UPDATE SET
                            spotify_user_id = EXCLUDED.spotify_user_id,
                            display_name = EXCLUDED.display_name,
                            scopes = EXCLUDED.scopes,
                            refresh_token = EXCLUDED.refresh_token,
                            access_token = EXCLUDED.access_token,
                            access_expires_at = EXCLUDED.access_expires_at,
                            connected_at = now(),
                            updated_at = now()
                        """)
                .param("userId", userId)
                .param("displayName", displayName)
                .param("scopes", scopes)
                .param("refreshToken", refreshToken)
                .param("accessToken", accessToken)
                .param("expiresAt", accessExpiresAt)
                .update();
    }

    /** Nach einem Refresh. Spotify liefert manchmal einen neuen Refresh-Token mit, sonst bleibt der alte. */
    public void updateTokens(String accessToken, OffsetDateTime accessExpiresAt, String newRefreshTokenOrNull) {
        jdbc.sql("""
                        UPDATE spotify_account
                           SET access_token = :accessToken,
                               access_expires_at = :expiresAt,
                               refresh_token = COALESCE(CAST(:refreshToken AS TEXT), refresh_token),
                               updated_at = now()
                         WHERE id = 1
                        """)
                .param("accessToken", accessToken)
                .param("expiresAt", accessExpiresAt)
                .param("refreshToken", newRefreshTokenOrNull)
                .update();
    }

    public void delete() {
        jdbc.sql("DELETE FROM spotify_account").update();
    }

}
