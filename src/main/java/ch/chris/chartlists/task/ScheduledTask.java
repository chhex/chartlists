package ch.chris.chartlists.task;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ein geplanter Task inklusive Zusammenfassung des letzten Laufs.
 *
 * @param cron Spring-Cron mit 6 Feldern (Sekunde Minute Stunde Tag Monat Wochentag)
 */
public record ScheduledTask(
        long id,
        String code,
        String name,
        String taskType,
        String chartCode,
        String chartName,
        String cron,
        boolean enabled,
        OffsetDateTime lastStartedAt,
        OffsetDateTime lastFinishedAt,
        String lastOutcome,
        String lastMessage,
        Long lastListId) {

    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Pattern DAILY = Pattern.compile("^0 (\\d{1,2}) (\\d{1,2}) \\* \\* \\*$");
    private static final Pattern HOURLY_ON_DAY =
            Pattern.compile("^0 (\\d{1,2}) (\\d{1,2})-(\\d{1,2}) \\* \\* (MON|TUE|WED|THU|FRI|SAT|SUN)$");
    private static final java.util.Map<String, String> DAYS = java.util.Map.of(
            "MON", "montags", "TUE", "dienstags", "WED", "mittwochs", "THU", "donnerstags",
            "FRI", "freitags", "SAT", "samstags", "SUN", "sonntags");

    /**
     * Readable schedule: "täglich 09:15", "freitags 12–23 Uhr stündlich (:05)"; several expressions
     * (separated by "|") joined with " + "; anything else as the cron expression itself.
     */
    public String cronDescription() {
        return String.join(" + ", Crons.split(cron).stream().map(ScheduledTask::describe).toList());
    }

    private static String describe(String part) {
        Matcher m = DAILY.matcher(part);
        if (m.matches()) {
            return String.format("täglich %02d:%02d", Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        }
        m = HOURLY_ON_DAY.matcher(part);
        if (m.matches()) {
            return String.format("%s %02d–%02d Uhr stündlich (:%02d)", DAYS.get(m.group(4)),
                    Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(1)));
        }
        return part;
    }

    public boolean hasRun() {
        return lastStartedAt != null;
    }

    public boolean isRunning() {
        return lastStartedAt != null && lastFinishedAt == null;
    }

    public String lastRunDisplay() {
        return lastStartedAt == null ? "–" : DATE_TIME.format(lastStartedAt.atZoneSameInstant(ZURICH));
    }

    public String lastOutcomeLabel() {
        if (lastStartedAt == null) {
            return "noch nie gelaufen";
        }
        if (lastOutcome == null) {
            return "läuft …";
        }
        return switch (lastOutcome) {
            case "CREATED" -> "neue Liste gespeichert";
            case "ALREADY_EXISTS" -> "bereits vorhanden";
            case "FAILED" -> "Fehler";
            case "DONE" -> "erledigt";
            default -> lastOutcome;
        };
    }

    /** CSS-Klasse fuer die Ergebnis-Anzeige. */
    public String lastOutcomeCss() {
        if (lastOutcome == null) {
            return "muted";
        }
        return switch (lastOutcome) {
            case "CREATED", "DONE" -> "ok";
            case "FAILED" -> "err";
            default -> "muted";
        };
    }

}
