package ch.chris.chartlists.spotify;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Encrypts Spotify tokens at rest with AES-256-GCM. The key comes from SPOTIFY_TOKEN_KEY
 * (base64, 32 bytes, e.g. {@code openssl rand -base64 32}) and lives only in the .env, never in the DB.
 * <p>
 * Stored format: {@code v1:<base64(iv || ciphertext+tag)>}. Values without the prefix are legacy
 * plaintext and are passed through on read (and encrypted at startup, see {@link TokenEncryptionMigrator}).
 * Without a key, tokens are stored in plaintext (local development) and the Spotify page shows a warning.
 */
@Component
public class TokenCipher {

    static final String PREFIX = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKey key;

    public TokenCipher(@Value("${app.spotify.token-key:}") String base64Key) {
        this.key = parseKey(base64Key);
    }

    static SecretKey parseKey(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("SPOTIFY_TOKEN_KEY is not valid base64 (create with: openssl rand -base64 32)");
        }
        if (bytes.length != 32) {
            throw new IllegalStateException("SPOTIFY_TOKEN_KEY must be 32 bytes (base64 of 32 random bytes), was "
                    + bytes.length + " (create with: openssl rand -base64 32)");
        }
        return new SecretKeySpec(bytes, "AES");
    }

    /** Key configured? */
    public boolean enabled() {
        return key != null;
    }

    public static boolean isEncrypted(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    public String encrypt(String plain) {
        if (plain == null || key == null) {
            return plain;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array();
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Token encryption failed", e);
        }
    }

    public String decrypt(String stored) {
        if (!isEncrypted(stored)) {
            return stored;   // null or legacy plaintext
        }
        if (key == null) {
            throw new IllegalStateException(
                    "Spotify tokens are encrypted but SPOTIFY_TOKEN_KEY is missing in the .env");
        }
        try {
            byte[] in = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            byte[] plain = c.doFinal(in, IV_BYTES, in.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException(
                    "Spotify token cannot be decrypted – was SPOTIFY_TOKEN_KEY changed? Reconnect the account.", e);
        }
    }
}
