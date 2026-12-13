package ch.chris.chartlists.chart;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class Fixtures {

    /** Gekuerzte Weekly-Seite vom 27.11.2026: 7 Zeilen mit Sonderfaellen (Tie, D, R, leere Spins). */
    public static final String BGT_WEEKLY = "/fixtures/bgt-weekly-2026-11-27.html";

    /** Gekuerzte RMR-Bluegrass-Seite vom 28.11.2026: 9 Zeilen (▲ ▼ NEW =, LW "-", gekuerzter Artist, Live, feat.). */
    public static final String RMR_BLUEGRASS = "/fixtures/rmr-bluegrass-2026-11-28.html";

    /** Gekuerzte RMR-Sub-Genre-Seite (Acoustic Blues) vom 5.12.2026: 5 Zeilen, keine Spalte "Sub Genre". */
    public static final String RMR_ACOUSTIC_BLUES = "/fixtures/rmr-acoustic-blues-2026-12-05.html";

    /** Gekuerzte Bluegrass-Unlimited-Seite (November 2026): 9 Sonderfaelle + 2 Zeilen der Vormonat-Liste. */
    public static final String BU_TOP30 = "/fixtures/bu-top30-2026-11.html";

    /** Bluegrass Today Monthly, posted 1.12.2026 (November airplay): full table, 31 rows incl. tie, D, R. */
    public static final String BGT_MONTHLY = "/fixtures/bgt-monthly-2026-12-01.html";

    /** Monitor Latino Salsa RD, annual 2026 up to 30.11.: data script only, 106 entries (ties at 74, 80, …). */
    public static final String ML_SALSA_RD = "/fixtures/ml-salsa-rd-2026.html";

    /** Monitor Latino Bachata RD, annual 2026 up to 30.11.: data script only, 100 entries, no ties. */
    public static final String ML_BACHATA_RD = "/fixtures/ml-bachata-rd-2026.html";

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
