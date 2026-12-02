package ch.chris.chartlists.web;

import ch.chris.chartlists.list.ChartList;
import ch.chris.chartlists.list.ChartListRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class ListController {

    private final ChartListRepository lists;

    public ListController(ChartListRepository lists) {
        this.lists = lists;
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
        return "list-detail";
    }

}
