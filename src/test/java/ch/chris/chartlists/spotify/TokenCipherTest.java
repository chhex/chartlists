package ch.chris.chartlists.spotify;

import ch.chris.chartlists.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenCipherTest {

    private static final String KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    private static final String OTHER_KEY = "YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODk=";

    @Test
    void roundTripWithRandomIv() {
        TokenCipher c = new TokenCipher(KEY);
        String a = c.encrypt("refresh-token-123");
        String b = c.encrypt("refresh-token-123");

        assertThat(a).startsWith("v1:").doesNotContain("refresh-token-123").isNotEqualTo(b);
        assertThat(c.decrypt(a)).isEqualTo("refresh-token-123");
        assertThat(c.decrypt(b)).isEqualTo("refresh-token-123");
    }

    @Test
    void legacyPlaintextAndNullPassThrough() {
        TokenCipher c = new TokenCipher(KEY);
        assertThat(c.decrypt("plain-old-token")).isEqualTo("plain-old-token");
        assertThat(c.decrypt(null)).isNull();
        assertThat(c.encrypt(null)).isNull();
    }

    @Test
    void withoutKeyTokensStayPlaintext() {
        TokenCipher c = new TokenCipher("");
        assertThat(c.enabled()).isFalse();
        assertThat(c.encrypt("t")).isEqualTo("t");
    }

    @Test
    void encryptedTokenWithoutKeyFailsClearly() {
        String stored = new TokenCipher(KEY).encrypt("t");
        assertThatThrownBy(() -> new TokenCipher("").decrypt(stored))
                .hasMessageContaining("SPOTIFY_TOKEN_KEY");
    }

    @Test
    void wrongKeyFailsClearly() {
        String stored = new TokenCipher(KEY).encrypt("t");
        assertThatThrownBy(() -> new TokenCipher(OTHER_KEY).decrypt(stored))
                .hasMessageContaining("SPOTIFY_TOKEN_KEY");
    }

    @Test
    void invalidKeysAreRejectedAtStartup() {
        assertThatThrownBy(() -> new TokenCipher("not base64 !!")).hasMessageContaining("base64");
        assertThatThrownBy(() -> new TokenCipher("c2hvcnQ=")).hasMessageContaining("32 bytes");
    }

    @Test
    void testKeyIsValid() {
        assertThat(new TokenCipher(AbstractIntegrationTest.TEST_TOKEN_KEY).enabled()).isTrue();
    }
}
