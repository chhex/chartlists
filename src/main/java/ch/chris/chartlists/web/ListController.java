package ch.chris.chartlists.web;

import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ListController {

    private static final Logger log = LoggerFactory.getLogger(ListController.class);

    private final ChartListRepository lists;
    private final boolean allowDelete;

    public ListController(ChartListRepository lists,
                          @Value("${app.dev.allow-delete:false}") boolean allowDelete) {
        this.lists = lists;
        this.allowDelete = allowDelete;
    }

    @GetMapping("/lists")
    public String all(Model model) {
        model.addAttribute("lists", lists.findAll());
        return "lists";
    }

    @GetMapping("/lists/{id}")
    public String detail(@PathVariable long id, Model model) {
        ChartList list = lists.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Liste " + id + " nicht gefunden"));
        model.addAttribute("list", list);
        model.addAttribute("entries", lists.findEntries(id));
        model.addAttribute("allowDelete", allowDelete);
        return "list-detail";
    }

    /** Entwicklungsphase: ganze Liste loeschen. Abschaltbar per app.dev.allow-delete=false. */
    @PostMapping("/lists/{id}/delete")
    public String delete(@PathVariable long id, RedirectAttributes redirect) {
        if (!allowDelete) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Löschen ist deaktiviert");
        }
        String title = lists.findById(id).map(ChartList::title).orElse("Liste " + id);
        if (lists.delete(id)) {
            log.info("Liste '{}' (id={}) geloescht", title, id);
            redirect.addFlashAttribute("success", "„" + title + "“ gelöscht.");
        } else {
            redirect.addFlashAttribute("info", "Liste " + id + " gab es nicht (mehr).");
        }
        return "redirect:/";
    }

}
