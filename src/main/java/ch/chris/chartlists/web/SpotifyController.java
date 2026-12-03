package ch.chris.chartlists.web;

import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Spotify-Seite: Konto verbinden (OAuth Authorization Code Flow), Status,
 * Testplaylist, Trennen.
 */
@Controller
public class SpotifyController {

    private static final Logger log = LoggerFactory.getLogger(SpotifyController.class);
    static final String STATE_ATTR = "spotifyOAuthState";

    private final SpotifyService spotify;

    public SpotifyController(SpotifyService spotify) {
        this.spotify = spotify;
    }

    @GetMapping("/spotify")
    public String page(Model model) {
        model.addAttribute("configured", spotify.configured());
        model.addAttribute("redirectUri", spotify.redirectUri());
        model.addAttribute("account", spotify.account().orElse(null));
        return "spotify";
    }

    /** Schritt 1: zu Spotify weiterleiten. */
    @GetMapping("/spotify/connect")
    public String connect(HttpSession session, RedirectAttributes redirect) {
        if (!spotify.configured()) {
            redirect.addFlashAttribute("error",
                    "Spotify nicht konfiguriert: SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET fehlen in der .env.");
            return "redirect:/spotify";
        }
        String state = SpotifyService.newState();
        session.setAttribute(STATE_ATTR, state);
        return "redirect:" + spotify.authorizeUrl(state);
    }

    /** Schritt 2: Spotify leitet hierher zurueck (Redirect-URI im Dashboard). */
    @GetMapping("/spotify/callback")
    public String callback(@RequestParam(required = false) String code,
                           @RequestParam(required = false) String state,
                           @RequestParam(required = false) String error,
                           HttpSession session,
                           RedirectAttributes redirect) {
        Object expected = session.getAttribute(STATE_ATTR);
        session.removeAttribute(STATE_ATTR);

        if (error != null) {
            redirect.addFlashAttribute("error", "Spotify hat die Verbindung abgelehnt: " + error);
            return "redirect:/spotify";
        }
        if (expected == null || !expected.equals(state)) {
            redirect.addFlashAttribute("error",
                    "Ungültiger oder abgelaufener Verbindungsversuch (state passt nicht) – bitte nochmals verbinden.");
            return "redirect:/spotify";
        }
        if (code == null || code.isBlank()) {
            redirect.addFlashAttribute("error", "Spotify hat keinen Code geliefert.");
            return "redirect:/spotify";
        }
        try {
            var account = spotify.connect(code);
            redirect.addFlashAttribute("success", "Mit Spotify verbunden als " + account.displayNameOrId() + ".");
        } catch (Exception e) {
            log.warn("Spotify-Verbindung fehlgeschlagen", e);
            redirect.addFlashAttribute("error", "Verbinden fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/test-playlist")
    public String testPlaylist(RedirectAttributes redirect) {
        try {
            CreatedPlaylist p = spotify.createTestPlaylist();
            redirect.addFlashAttribute("success", "Testplaylist „" + p.name() + "“ angelegt.");
            redirect.addFlashAttribute("playlistUrl", p.url());
        } catch (Exception e) {
            log.warn("Testplaylist fehlgeschlagen", e);
            redirect.addFlashAttribute("error", "Testplaylist fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/disconnect")
    public String disconnect(RedirectAttributes redirect) {
        spotify.disconnect();
        redirect.addFlashAttribute("info", "Spotify-Konto getrennt (Tokens gelöscht).");
        return "redirect:/spotify";
    }

}
