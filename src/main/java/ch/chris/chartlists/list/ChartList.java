package ch.chris.chartlists.list;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Eine datierte Veroeffentlichung eines Charts (ohne Eintraege), z.B. "Bluegrass Today Weekly – 27.11.2026". */
public record ChartList(
        long id,
        Long chartId,
        String chartName,
        Long siteId,
        String siteName,
        String origin,
        String title,
        LocalDate chartDate,
        OffsetDateTime scrapedAt,
        int entryCount) {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");

    public String chartDateDisplay() {
        return chartDate == null ? "" : DATE.format(chartDate);
    }

    public String scrapedAtDisplay() {
        return scrapedAt == null ? "" : DATE_TIME.format(scrapedAt.atZoneSameInstant(ZURICH));
    }

}
