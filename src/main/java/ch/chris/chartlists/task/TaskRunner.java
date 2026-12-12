package ch.chris.chartlists.task;

import ch.chris.chartlists.chart.ScrapeService;
import ch.chris.chartlists.chart.ScrapeService.ScrapeResult;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.playlist.PlaylistWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fuehrt einen Task aus - egal ob vom Scheduler oder per "Jetzt ausfuehren".
 * Jeder Lauf wird in task_run protokolliert; Fehler werden dort festgehalten
 * statt nach oben durchzuschlagen. Pro Task laeuft hoechstens ein Lauf gleichzeitig.
 */
@Service
public class TaskRunner {

    private static final Logger log = LoggerFactory.getLogger(TaskRunner.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Ergebnis eines Laufs; busy = wurde nicht gestartet, weil schon einer laeuft. */
    public record RunResult(boolean busy, String outcome, String message, Long chartListId) {

        static RunResult alreadyRunning() {
            return new RunResult(true, null, "Läuft bereits", null);
        }

        public boolean failed() {
            return "FAILED".equals(outcome);
        }
    }

    private final TaskRepository tasks;
    private final ScrapeService scrapeService;
    private final MatchService matchService;
    private final PlaylistWriter playlistWriter;
    private final PlaylistRepository playlistRepository;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public TaskRunner(TaskRepository tasks, ScrapeService scrapeService, MatchService matchService,
                      PlaylistWriter playlistWriter, PlaylistRepository playlistRepository) {
        this.tasks = tasks;
        this.scrapeService = scrapeService;
        this.matchService = matchService;
        this.playlistWriter = playlistWriter;
        this.playlistRepository = playlistRepository;
    }

    /**
     * A new list does not wait for the daily tasks: search its songs and write its playlist right away
     * (only if the playlist exists or has an owner, see {@link PlaylistWriter#writeIfReady}).
     * Errors here do not fail the scrape; the daily MATCH and PLAYLIST tasks remain as a safety net.
     */
    String afterNewList(long listId) {
        StringBuilder sb = new StringBuilder();
        try {
            MatchService.Summary m = matchService.run(listId, false);
            sb.append(" Matching: ").append(m.searched() == 0 ? "nichts zu suchen" : m.text()).append('.');
        } catch (Exception e) {
            log.warn("Matching after new list {} failed", listId, e);
            sb.append(" Matching fehlgeschlagen: ").append(e.getMessage()).append('.');
        }
        try {
            playlistRepository.chartIdOfList(listId)
                    .flatMap(playlistWriter::writeIfReady)
                    .ifPresent(p -> sb.append(" Playlist ").append(p.text()).append('.'));
        } catch (Exception e) {
            log.warn("Writing playlist after new list {} failed", listId, e);
            sb.append(" Playlist fehlgeschlagen: ").append(e.getMessage()).append('.');
        }
        return sb.toString();
    }

    public RunResult run(String code, TaskTrigger trigger) {
        ScheduledTask task = tasks.findByCode(code)
                .orElseThrow(() -> new IllegalArgumentException("Unbekannter Task: " + code));

        if (!running.add(code)) {
            log.info("Task {} ({}) uebersprungen: laeuft bereits", code, trigger);
            return RunResult.alreadyRunning();
        }
        long runId = tasks.startRun(task.id(), trigger);
        String outcome;
        String message;
        Long listId = null;
        try {
            switch (task.taskType()) {
                case "SCRAPE" -> {
                    ScrapeResult r = scrapeService.scrape(task.chartCode());
                    outcome = r.outcome().name();
                    listId = r.listId();
                    String date = DATE.format(r.chartDate());
                    message = switch (r.outcome()) {
                        case CREATED -> "Liste vom " + date + " mit " + r.entryCount() + " Einträgen gespeichert."
                                + afterNewList(r.listId());
                        case ALREADY_EXISTS -> "Liste vom " + date + " ist bereits vorhanden – nichts gespeichert.";
                    };
                }
                case "MATCH" -> {
                    MatchService.Summary m = matchService.run(null, false);
                    outcome = "DONE";
                    message = m.searched() == 0 ? "Nichts zu suchen – alle Suchbasen bereits gesucht." : m.text();
                }
                case "PLAYLIST" -> {
                    PlaylistWriter.Summary p = playlistWriter.writeAll();
                    outcome = p.failed() ? "FAILED" : "DONE";
                    message = p.text();
                }
                default -> throw new IllegalStateException("Unbekannter Task-Typ: " + task.taskType());
            }
            log.info("Task {} ({}): {} – {}", code, trigger, outcome, message);
        } catch (Exception e) {
            outcome = "FAILED";
            message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            log.warn("Task {} ({}) fehlgeschlagen", code, trigger, e);
        } finally {
            running.remove(code);
        }
        tasks.finishRun(runId, outcome, message, listId);
        return new RunResult(false, outcome, message, listId);
    }

}
