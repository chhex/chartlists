package ch.chris.chartlists.web;

import ch.chris.chartlists.task.ScheduledTask;
import ch.chris.chartlists.task.TaskRepository;
import ch.chris.chartlists.task.TaskRunner;
import ch.chris.chartlists.task.TaskRunner.RunResult;
import ch.chris.chartlists.task.TaskSchedulerService;
import ch.chris.chartlists.task.TaskTrigger;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.format.DateTimeFormatter;
import java.util.List;

/** Tasks-Seite: geplante Tasks anzeigen, sofort ausfuehren, aktivieren/deaktivieren. */
@Controller
public class TaskController {

    private static final DateTimeFormatter NEXT_RUN = DateTimeFormatter.ofPattern("EE dd.MM.yyyy HH:mm",
            java.util.Locale.GERMAN);

    /** Zeile fuer die Anzeige: Task plus berechneter naechster Lauf. */
    public record TaskRow(ScheduledTask task, String nextRun) {
    }

    private final TaskRepository tasks;
    private final TaskRunner runner;
    private final TaskSchedulerService scheduler;

    public TaskController(TaskRepository tasks, TaskRunner runner, TaskSchedulerService scheduler) {
        this.tasks = tasks;
        this.runner = runner;
        this.scheduler = scheduler;
    }

    @GetMapping("/tasks")
    public String tasks(Model model) {
        List<TaskRow> rows = tasks.findAll().stream()
                .map(t -> new TaskRow(t, scheduler.nextRun(t).map(NEXT_RUN::format).orElse("–")))
                .toList();
        model.addAttribute("rows", rows);
        model.addAttribute("schedulerEnabled", scheduler.isGloballyEnabled());
        return "tasks";
    }

    @PostMapping("/tasks/{code}/run")
    public String run(@PathVariable String code, RedirectAttributes redirect) {
        try {
            RunResult r = runner.run(code, TaskTrigger.MANUAL);
            if (r.busy()) {
                redirect.addFlashAttribute("info", code + " läuft bereits – bitte kurz warten.");
            } else if (r.failed()) {
                redirect.addFlashAttribute("error", code + " fehlgeschlagen: " + r.message());
            } else if ("CREATED".equals(r.outcome()) || "DONE".equals(r.outcome())) {
                redirect.addFlashAttribute("success", code + ": " + r.message());
            } else {
                redirect.addFlashAttribute("info", code + ": " + r.message());
            }
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/tasks";
    }

    @PostMapping("/tasks/{code}/enable")
    public String enable(@PathVariable String code, RedirectAttributes redirect) {
        return toggle(code, true, redirect);
    }

    @PostMapping("/tasks/{code}/disable")
    public String disable(@PathVariable String code, RedirectAttributes redirect) {
        return toggle(code, false, redirect);
    }

    private String toggle(String code, boolean enabled, RedirectAttributes redirect) {
        try {
            scheduler.setEnabled(code, enabled);
            redirect.addFlashAttribute("success", code + (enabled ? " aktiviert." : " deaktiviert."));
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/tasks";
    }

}
