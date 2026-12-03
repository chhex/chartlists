package ch.chris.chartlists.task;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Meldet die aktiven Tasks dynamisch beim {@link TaskScheduler} an.
 * Aktivieren/Deaktivieren wirkt sofort, ohne Neustart. Global abschaltbar
 * ueber app.scheduler.enabled (lokal aus, auf dem NUC an).
 */
@Service
public class TaskSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(TaskSchedulerService.class);

    private final TaskScheduler scheduler;
    private final TaskRepository tasks;
    private final TaskRunner runner;
    private final boolean globallyEnabled;
    private final ZoneId zone;
    private final Map<String, ScheduledFuture<?>> registered = new ConcurrentHashMap<>();

    public TaskSchedulerService(TaskScheduler scheduler,
                                TaskRepository tasks,
                                TaskRunner runner,
                                @Value("${app.scheduler.enabled:false}") boolean globallyEnabled,
                                @Value("${app.scheduler.zone:Europe/Zurich}") String zone) {
        this.scheduler = scheduler;
        this.tasks = tasks;
        this.runner = runner;
        this.globallyEnabled = globallyEnabled;
        this.zone = ZoneId.of(zone);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerEnabledTasks() {
        if (!globallyEnabled) {
            log.info("Scheduler global deaktiviert (app.scheduler.enabled=false) – keine Tasks angemeldet");
            return;
        }
        tasks.findAll().stream()
                .filter(ScheduledTask::enabled)
                .forEach(this::register);
    }

    public boolean isGloballyEnabled() {
        return globallyEnabled;
    }

    public boolean isRegistered(String code) {
        return registered.containsKey(code);
    }

    /** Persistiert den Status und meldet den Task sofort an bzw. ab. */
    public void setEnabled(String code, boolean enabled) {
        if (!tasks.setEnabled(code, enabled)) {
            throw new IllegalArgumentException("Unbekannter Task: " + code);
        }
        if (enabled) {
            if (globallyEnabled) {
                tasks.findByCode(code).ifPresent(this::register);
            }
        } else {
            cancel(code);
        }
    }

    /** Naechste Ausfuehrung, sofern der Task tatsaechlich geplant ist. */
    public Optional<ZonedDateTime> nextRun(ScheduledTask task) {
        if (!globallyEnabled || !task.enabled()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(CronExpression.parse(task.cron()).next(ZonedDateTime.now(zone)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private void register(ScheduledTask task) {
        cancel(task.code());
        try {
            String code = task.code();
            ScheduledFuture<?> future = scheduler.schedule(
                    () -> runner.run(code, TaskTrigger.SCHEDULED),
                    new CronTrigger(task.cron(), zone));
            if (future != null) {
                registered.put(code, future);
            }
            log.info("Task {} angemeldet ({}, Zone {})", code, task.cron(), zone);
        } catch (IllegalArgumentException e) {
            log.error("Task {} nicht angemeldet: ungueltiger Cron '{}'", task.code(), task.cron(), e);
        }
    }

    private void cancel(String code) {
        ScheduledFuture<?> future = registered.remove(code);
        if (future != null) {
            future.cancel(false);
            log.info("Task {} abgemeldet", code);
        }
    }

}
