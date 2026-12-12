package ch.chris.chartlists.spotify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** At startup: encrypt tokens that are still stored in plaintext (once SPOTIFY_TOKEN_KEY is set). */
@Component
public class TokenEncryptionMigrator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TokenEncryptionMigrator.class);

    private final SpotifyAccountRepository accounts;
    private final TokenCipher cipher;

    public TokenEncryptionMigrator(SpotifyAccountRepository accounts, TokenCipher cipher) {
        this.accounts = accounts;
        this.cipher = cipher;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!cipher.enabled()) {
            log.warn("SPOTIFY_TOKEN_KEY not set – Spotify tokens are stored in plaintext");
            return;
        }
        int n = accounts.encryptPlaintextTokens();
        if (n > 0) {
            log.info("Encrypted Spotify tokens of {} account(s)", n);
        }
    }
}
