package ch.chris.chartlists.web;

import ch.chris.chartlists.match.MatchRepository;
import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.match.QueueRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Anzahl offener Songs fuer die Navigation ("Queue (2)") auf jeder Seite. */
@ControllerAdvice
public class QueueCountAdvice {

    private static final Logger log = LoggerFactory.getLogger(QueueCountAdvice.class);

    private final QueueRepository queue;
    private final MatchRepository matches;

    public QueueCountAdvice(QueueRepository queue, MatchRepository matches) {
        this.queue = queue;
        this.matches = matches;
    }

    @ModelAttribute("queueCount")
    public Integer queueCount() {
        try {
            return matches.musicServiceId(MatchService.SPOTIFY).map(queue::count).orElse(0);
        } catch (Exception e) {
            log.debug("Queue-Zaehler nicht verfuegbar: {}", e.getMessage());
            return 0;   // Navigation darf nie an der Queue scheitern
        }
    }
}
