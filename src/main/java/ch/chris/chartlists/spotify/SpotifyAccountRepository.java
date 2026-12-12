package ch.chris.chartlists.spotify;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Connected Spotify accounts. Tokens are encrypted on write and decrypted on read ({@link TokenCipher});
 * callers only ever see plaintext tokens.
 */
@Repository
public class SpotifyAccountRepository {

    private final JdbcClient jdbc;
    private final TokenCipher cipher;

    public SpotifyAccountRepository(JdbcClient jdbc, TokenCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    private SpotifyAccount map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new SpotifyAccount(
                rs.getLong("id"),
                rs.getString("spotify_user_id"),
                rs.getString("display_name"),
                rs.getString("scopes"),
                cipher.decrypt(rs.getString("refresh_token")),
                cipher.decrypt(rs.getString("access_token")),
                rs.getObject("access_expires_at", OffsetDateTime.class),
                rs.getObject("connected_at", OffsetDateTime.class),
                rs.getBoolean("is_default"),
                rs.getString("note"));
    }

    /** Default account first, then in connection order. */
    public List<SpotifyAccount> findAll() {
        return jdbc.sql("SELECT * FROM spotify_account ORDER BY is_default DESC, id").query(this::map).list();
    }

    public Optional<SpotifyAccount> findById(long id) {
        return jdbc.sql("SELECT * FROM spotify_account WHERE id = :id").param("id", id).query(this::map).optional();
    }

    public Optional<SpotifyAccount> findDefault() {
        return jdbc.sql("SELECT * FROM spotify_account WHERE is_default").query(this::map).optional();
    }

    public Optional<SpotifyAccount> findByUserId(String userId) {
        return jdbc.sql("SELECT * FROM spotify_account WHERE spotify_user_id = :userId")
                .param("userId", userId).query(this::map).optional();
    }

    /** Connect without a note (admin connecting an account himself). */
    public long save(String userId, String displayName, String scopes,
                     String refreshToken, String accessToken, OffsetDateTime accessExpiresAt) {
        return save(userId, displayName, scopes, refreshToken, accessToken, accessExpiresAt, null);
    }

    /**
     * Connect or reconnect: one row per Spotify user. Reconnecting replaces the tokens, resets connected_at
     * and keeps default flag and note (unless a new note is given). The first account becomes the default.
     */
    public long save(String userId, String displayName, String scopes,
                     String refreshToken, String accessToken, OffsetDateTime accessExpiresAt, String note) {
        return jdbc.sql("""
                        INSERT INTO spotify_account (spotify_user_id, display_name, scopes, refresh_token,
                                                     access_token, access_expires_at, connected_at, updated_at,
                                                     is_default, note)
                        SELECT :userId, :displayName, :scopes, :refreshToken, :accessToken, :expiresAt, now(), now(),
                               NOT EXISTS (SELECT 1 FROM spotify_account WHERE is_default), :note
                        ON CONFLICT (spotify_user_id) DO UPDATE SET
                            display_name = EXCLUDED.display_name,
                            scopes = EXCLUDED.scopes,
                            refresh_token = EXCLUDED.refresh_token,
                            access_token = EXCLUDED.access_token,
                            access_expires_at = EXCLUDED.access_expires_at,
                            connected_at = now(),
                            updated_at = now(),
                            note = COALESCE(EXCLUDED.note, spotify_account.note)
                        RETURNING id
                        """)
                .param("userId", userId)
                .param("displayName", displayName)
                .param("scopes", scopes)
                .param("refreshToken", cipher.encrypt(refreshToken))
                .param("accessToken", cipher.encrypt(accessToken))
                .param("expiresAt", accessExpiresAt)
                .param("note", note == null || note.isBlank() ? null : note.trim())
                .query(Long.class)
                .single();
    }

    /** After a refresh. Spotify sometimes sends a new refresh token, otherwise the old one stays. */
    public void updateTokens(long id, String accessToken, OffsetDateTime accessExpiresAt, String newRefreshTokenOrNull) {
        jdbc.sql("""
                        UPDATE spotify_account
                           SET access_token = :accessToken,
                               access_expires_at = :expiresAt,
                               refresh_token = COALESCE(CAST(:refreshToken AS TEXT), refresh_token),
                               updated_at = now()
                         WHERE id = :id
                        """)
                .param("accessToken", cipher.encrypt(accessToken))
                .param("expiresAt", accessExpiresAt)
                .param("refreshToken", cipher.encrypt(newRefreshTokenOrNull))
                .param("id", id)
                .update();
    }

    @Transactional
    public void setDefault(long id) {
        jdbc.sql("UPDATE spotify_account SET is_default = false WHERE is_default AND id <> :id").param("id", id).update();
        jdbc.sql("UPDATE spotify_account SET is_default = true WHERE id = :id").param("id", id).update();
    }

    /** Playlists this account owns (created or adopted). */
    public int playlistCount(long id) {
        return jdbc.sql("SELECT count(*) FROM CHART_PLAYLIST WHERE SPOTIFY_ACCOUNT_ID = :id AND EXTERNAL_ID IS NOT NULL")
                .param("id", id).query(Integer.class).single();
    }

    public void delete(long id) {
        jdbc.sql("DELETE FROM spotify_account WHERE id = :id").param("id", id).update();
    }

    /** Tests: start without any account. Playlist owners are cleared by the foreign key (ON DELETE SET NULL). */
    public void deleteAll() {
        jdbc.sql("DELETE FROM spotify_account").update();
    }

    /** Encrypts tokens still stored in plaintext. Returns the number of accounts changed. */
    @Transactional
    public int encryptPlaintextTokens() {
        if (!cipher.enabled()) {
            return 0;
        }
        record Raw(long id, String refresh, String access) {
        }
        List<Raw> raw = jdbc.sql("SELECT id, refresh_token, access_token FROM spotify_account")
                .query((rs, i) -> new Raw(rs.getLong(1), rs.getString(2), rs.getString(3))).list();
        int changed = 0;
        for (Raw r : raw) {
            boolean refreshPlain = !TokenCipher.isEncrypted(r.refresh());
            boolean accessPlain = r.access() != null && !TokenCipher.isEncrypted(r.access());
            if (refreshPlain || accessPlain) {
                jdbc.sql("UPDATE spotify_account SET refresh_token = :refresh, access_token = :access WHERE id = :id")
                        .param("refresh", refreshPlain ? cipher.encrypt(r.refresh()) : r.refresh())
                        .param("access", accessPlain ? cipher.encrypt(r.access()) : r.access())
                        .param("id", r.id())
                        .update();
                changed++;
            }
        }
        return changed;
    }

    /** For the status display: are any tokens stored in plaintext? */
    public boolean anyPlaintextTokens() {
        return jdbc.sql("SELECT count(*) FROM spotify_account WHERE refresh_token NOT LIKE 'v1:%'")
                .query(Integer.class).single() > 0;
    }
}
