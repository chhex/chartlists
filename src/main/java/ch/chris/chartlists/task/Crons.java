package ch.chris.chartlists.task;

import org.springframework.scheduling.Trigger;
import org.springframework.scheduling.TriggerContext;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A task's CRON column may hold several Spring cron expressions separated by "|", e.g.
 * {@code 0 15 9 * * * | 0 5 12-23 * * FRI} (daily 09:15 plus hourly on Friday afternoons).
 * The task runs at the earliest next time of any of them.
 */
public final class Crons {

    private Crons() {
    }

    public static List<String> split(String cron) {
        return Arrays.stream(cron == null ? new String[0] : cron.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** Throws IllegalArgumentException if any part is invalid or there is none. */
    public static List<CronExpression> parse(String cron) {
        List<String> parts = split(cron);
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("Empty cron");
        }
        return parts.stream().map(CronExpression::parse).toList();
    }

    public static Trigger trigger(String cron, ZoneId zone) {
        parse(cron);   // validate all parts first
        List<CronTrigger> triggers = split(cron).stream().map(c -> new CronTrigger(c, zone)).toList();
        return triggers.size() == 1 ? triggers.get(0) : new AnyOf(triggers);
    }

    public static Optional<ZonedDateTime> next(String cron, ZonedDateTime from) {
        return parse(cron).stream()
                .map(e -> e.next(from))
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder());
    }

    /** Earliest next execution of several cron triggers. */
    record AnyOf(List<CronTrigger> triggers) implements Trigger {
        @Override
        public Instant nextExecution(TriggerContext ctx) {
            return triggers.stream()
                    .map(t -> t.nextExecution(ctx))
                    .filter(Objects::nonNull)
                    .min(Comparator.naturalOrder())
                    .orElse(null);
        }
    }
}
