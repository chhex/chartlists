package ch.chris.chartlists.web;

import ch.chris.chartlists.spotify.InvitationRepository;
import ch.chris.chartlists.spotify.InvitationRepository.Invitation;
import ch.chris.chartlists.spotify.SpotifyAccount;
import ch.chris.chartlists.spotify.SpotifyService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Optional;

/**
 * Public invitation pages (Cloudflare Access bypass for /invite/ and /spotify/callback).
 * The invited person sees only these pages and Spotify's consent page – never the app.
 * Pages are in English (Bluegrass Today) and self-contained (no CSS from the protected part).
 */
@Controller
public class InviteController {

    private static final Logger log = LoggerFactory.getLogger(InviteController.class);

    private final SpotifyService spotify;
    private final InvitationRepository invitations;

    public InviteController(SpotifyService spotify, InvitationRepository invitations) {
        this.spotify = spotify;
        this.invitations = invitations;
    }

    /** Landing page: what this is about, then a button to Spotify. Nothing is consumed here. */
    @GetMapping("/invite/{token}")
    public String landing(@PathVariable String token, Model model) {
        Optional<Invitation> inv = invitations.findByToken(token).filter(Invitation::valid);
        if (inv.isEmpty() || !spotify.configured()) {
            return invalid(model);
        }
        model.addAttribute("token", token);
        model.addAttribute("note", inv.get().note());
        model.addAttribute("expires", inv.get().expiresAtDisplay());
        return "invite";
    }

    @GetMapping("/invite/{token}/go")
    public String go(@PathVariable String token, HttpSession session, Model model) {
        Optional<Invitation> inv = invitations.findByToken(token).filter(Invitation::valid);
        if (inv.isEmpty() || !spotify.configured()) {
            return invalid(model);
        }
        String state = SpotifyService.newState();
        session.setAttribute(SpotifyController.STATE_ATTR, state);
        session.setAttribute(SpotifyController.INVITE_ATTR, inv.get().id());
        return "redirect:" + spotify.authorizeUrl(state);
    }

    /** Called from the shared callback when the session belongs to an invitation. */
    static String finish(long invitationId, String code, String state, String error, Object expectedState,
                         SpotifyService spotify, InvitationRepository invitations, Model model) {
        if (error != null) {
            return result(model, false, "Not connected",
                    "You declined the connection on Spotify (" + error + "). Nothing was stored. "
                            + "If this was a mistake, open the invitation link again.");
        }
        if (expectedState == null || !expectedState.equals(state) || code == null || code.isBlank()) {
            return result(model, false, "Not connected",
                    "This connection attempt is invalid or has expired. Please open the invitation link again.");
        }
        Invitation inv = invitations.findById(invitationId).filter(Invitation::valid).orElse(null);
        if (inv == null) {
            return invalid(model);
        }
        try {
            SpotifyAccount account = spotify.connect(code, inv.note());
            if (!invitations.markUsed(inv.id(), account.id())) {
                log.warn("Invitation {} was used concurrently", inv.id());
            }
            log.info("Invitation '{}' accepted by {}", inv.note(), account.displayNameOrId());
            model.addAttribute("accountName", account.displayNameOrId());
            return result(model, true, "Connected – thank you!",
                    "Your Spotify account is now connected. You can close this page.");
        } catch (Exception e) {
            log.warn("Invitation {} failed", inv.id(), e);
            return result(model, false, "Connection failed",
                    "Spotify accepted, but the account could not be connected. Please let the person who "
                            + "invited you know – they may need to add your Spotify e-mail address to the app first. "
                            + "The invitation link stays valid.");
        }
    }

    private static String invalid(Model model) {
        return result(model, false, "Invitation not valid",
                "This invitation link is invalid, has already been used or has expired. "
                        + "Please ask for a new one.");
    }

    private static String result(Model model, boolean ok, String title, String message) {
        model.addAttribute("ok", ok);
        model.addAttribute("title", title);
        model.addAttribute("message", message);
        return "invite-result";
    }
}
