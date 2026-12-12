package ch.chris.chartlists.web;

import ch.chris.chartlists.match.MatchService;
import ch.chris.chartlists.playlist.PlaylistOwnership;
import ch.chris.chartlists.playlist.PlaylistRepository;
import ch.chris.chartlists.spotify.InvitationRepository;
import ch.chris.chartlists.spotify.InvitationRepository.Invitation;
import ch.chris.chartlists.spotify.SpotifyAccount;
import ch.chris.chartlists.spotify.SpotifyApi.CreatedPlaylist;
import ch.chris.chartlists.spotify.SpotifyService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Spotify admin pages (behind Cloudflare Access): accounts, invitations, playlist owners.
 * The OAuth callback is shared with invitations (see {@link InviteController}) and must be reachable
 * without login, because invited people have no access to the app.
 */
@Controller
public class SpotifyController {

    private static final Logger log = LoggerFactory.getLogger(SpotifyController.class);
    static final String STATE_ATTR = "spotifyOAuthState";
    static final String INVITE_ATTR = "spotifyInvitationId";
    static final Duration INVITATION_VALIDITY = Duration.ofHours(48);

    private final SpotifyService spotify;
    private final InvitationRepository invitations;
    private final PlaylistRepository playlists;
    private final PlaylistOwnership ownership;
    private final MatchService matchService;

    public SpotifyController(SpotifyService spotify, InvitationRepository invitations, PlaylistRepository playlists,
                             PlaylistOwnership ownership, MatchService matchService) {
        this.spotify = spotify;
        this.invitations = invitations;
        this.playlists = playlists;
        this.ownership = ownership;
        this.matchService = matchService;
    }

    @GetMapping("/spotify")
    public String page(Model model) {
        model.addAttribute("configured", spotify.configured());
        model.addAttribute("redirectUri", spotify.redirectUri());
        model.addAttribute("accounts", spotify.accounts());
        model.addAttribute("invitations", invitations.recent());
        model.addAttribute("encryptionKeySet", spotify.encryptionKeySet());
        model.addAttribute("tokensEncrypted", spotify.tokensEncrypted());
        return "spotify";
    }

    /** Connect an account yourself: redirect to Spotify (the consent page allows switching user). */
    @GetMapping("/spotify/connect")
    public String connect(HttpSession session, RedirectAttributes redirect) {
        if (!spotify.configured()) {
            redirect.addFlashAttribute("error",
                    "Spotify nicht konfiguriert: SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET fehlen in der .env.");
            return "redirect:/spotify";
        }
        String state = SpotifyService.newState();
        session.setAttribute(STATE_ATTR, state);
        session.removeAttribute(INVITE_ATTR);
        return "redirect:" + spotify.authorizeUrl(state);
    }

    /** Spotify redirects here (redirect URI in the dashboard) – for admin connects and invitations. */
    @GetMapping("/spotify/callback")
    public String callback(@RequestParam(required = false) String code,
                           @RequestParam(required = false) String state,
                           @RequestParam(required = false) String error,
                           HttpSession session,
                           Model model,
                           RedirectAttributes redirect) {
        Object expected = session.getAttribute(STATE_ATTR);
        Object invitationId = session.getAttribute(INVITE_ATTR);
        session.removeAttribute(STATE_ATTR);
        session.removeAttribute(INVITE_ATTR);

        if (invitationId instanceof Long id) {
            return InviteController.finish(id, code, state, error, expected, spotify, invitations, model);
        }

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
            SpotifyAccount account = spotify.connect(code);
            redirect.addFlashAttribute("success", "Mit Spotify verbunden als " + account.displayNameOrId()
                    + (account.isDefault() ? " (Standardkonto)." : "."));
        } catch (Exception e) {
            log.warn("Spotify connect failed", e);
            redirect.addFlashAttribute("error", "Verbinden fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/accounts/{id}/test-playlist")
    public String testPlaylist(@PathVariable long id, RedirectAttributes redirect) {
        try {
            CreatedPlaylist p = spotify.createTestPlaylist(id);
            redirect.addFlashAttribute("success", "Testplaylist „" + p.name() + "“ angelegt.");
            redirect.addFlashAttribute("playlistUrl", p.url());
        } catch (Exception e) {
            log.warn("Test playlist failed", e);
            redirect.addFlashAttribute("error", "Testplaylist fehlgeschlagen: " + e.getMessage());
        }
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/accounts/{id}/default")
    public String setDefault(@PathVariable long id, RedirectAttributes redirect) {
        try {
            spotify.setDefault(id);
            redirect.addFlashAttribute("success", "Standardkonto geändert.");
        } catch (Exception e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/accounts/{id}/disconnect")
    public String disconnect(@PathVariable long id, RedirectAttributes redirect) {
        try {
            SpotifyAccount a = spotify.disconnect(id);
            redirect.addFlashAttribute("info", a.displayNameOrId() + " getrennt (Tokens gelöscht).");
        } catch (Exception e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/spotify";
    }

    /** New one-time invitation link. The link is shown once; only its hash is stored. */
    @PostMapping("/spotify/invitations")
    public String invite(@RequestParam String note, RedirectAttributes redirect) {
        if (note == null || note.isBlank()) {
            redirect.addFlashAttribute("error", "Bitte angeben, für wen die Einladung ist.");
            return "redirect:/spotify";
        }
        String token = SpotifyService.newState();
        OffsetDateTime expires = OffsetDateTime.now().plus(INVITATION_VALIDITY);
        invitations.create(token, note.trim(), expires);
        String link = spotify.baseUrl() + "/invite/" + token;
        log.info("Invitation created for '{}'", note.trim());
        redirect.addFlashAttribute("success", "Einladung für „" + note.trim() + "“ erstellt – Link jetzt kopieren, "
                + "er wird nur einmal angezeigt.");
        redirect.addFlashAttribute("inviteLink", link);
        return "redirect:/spotify";
    }

    @PostMapping("/spotify/invitations/{id}/delete")
    public String deleteInvitation(@PathVariable long id, RedirectAttributes redirect) {
        String note = invitations.findById(id).map(Invitation::note).orElse("?");
        invitations.delete(id);
        redirect.addFlashAttribute("info", "Einladung für „" + note + "“ gelöscht.");
        return "redirect:/spotify";
    }

    @GetMapping("/spotify/playlists")
    public String playlists(Model model) {
        model.addAttribute("targets", playlists.targets(matchService.spotifyServiceId()));
        model.addAttribute("accounts", spotify.accounts());
        model.addAttribute("defaultAccount", spotify.account().orElse(null));
        return "spotify-playlists";
    }

    @PostMapping("/spotify/playlists/{id}/account")
    public String reassign(@PathVariable long id, @RequestParam long accountId,
                           @RequestParam(defaultValue = "false") boolean removeOld, RedirectAttributes redirect) {
        try {
            flash(redirect, ownership.reassign(id, accountId, removeOld));
        } catch (Exception e) {
            log.warn("Reassigning playlist {} failed", id, e);
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/spotify/playlists#p" + id;
    }

    @PostMapping("/spotify/playlists/{id}/adopt")
    public String adopt(@PathVariable long id, @RequestParam String link, @RequestParam long accountId,
                        @RequestParam(defaultValue = "false") boolean removeOld, RedirectAttributes redirect) {
        try {
            flash(redirect, ownership.adopt(id, link, accountId, removeOld));
        } catch (Exception e) {
            log.warn("Adopting playlist for {} failed", id, e);
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/spotify/playlists#p" + id;
    }

    private static void flash(RedirectAttributes redirect, PlaylistOwnership.Result r) {
        redirect.addFlashAttribute(r.ok() ? "success" : "error", r.message());
    }

}
