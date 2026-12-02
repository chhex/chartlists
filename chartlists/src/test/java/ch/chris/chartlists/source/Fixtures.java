package ch.chris.chartlists.source;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class Fixtures {

    /** Gekuerzte Weekly-Seite vom 27.11.2026: 7 Zeilen mit Sonderfaellen (Tie, D, R, leere Spins). */
    public static final String BGT_WEEKLY = "/fixtures/bgt-weekly-2026-11-27.html";

    private Fixtures() {
    }

    public static String load(String path) {
        try (InputStream in = Fixtures.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("Fixture nicht gefunden: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

}
