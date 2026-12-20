package ch.chris.chartlists.importer;

import ch.chris.chartlists.playlist.PlaylistWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Every 5 minutes: writes the playlists of embargoed lists whose release time has come. A run without a newly
 * released list does nothing; after a restart or a failed write the next run catches up. Runs only when the
 * scheduler is switched on (app.scheduler.enabled), like the tasks.
 */
@Component
public class ReleaseWatcher {

    private static final Logger log = LoggerFactory.getLogger(ReleaseWatcher.class);
    static final Duration INTERVAL = Duration.ofMinutes(5);

    private final TaskScheduler scheduler;
    private final PlaylistWriter writer;
    private final boolean enabled;

    public ReleaseWatcher(TaskScheduler scheduler, PlaylistWriter writer,
                          @Value("${app.scheduler.enabled:false}") boolean enabled) {
        this.scheduler = scheduler;
        this.writer = writer;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (enabled) {
            scheduler.scheduleWithFixedDelay(this::run, Instant.now().plusSeconds(60), INTERVAL);
        }
    }

    public void run() {
        try {
            writer.writeReleased();
        } catch (Exception e) {
            log.warn("Writing released lists failed", e);
        }
    }
}
