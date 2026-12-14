package ch.chris.chartlists.playlist;

import ch.chris.chartlists.playlist.PlaylistRepository.Target;
import ch.chris.chartlists.spotify.SpotifyAccount;
import ch.chris.chartlists.spotify.SpotifyApi;
import ch.chris.chartlists.spotify.SpotifyApi.PlaylistInfo;
import ch.chris.chartlists.spotify.SpotifyLinks;
import ch.chris.chartlists.spotify.SpotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * Which account owns a chart's playlist. A playlist belongs to exactly one account; whoever else wants it
 * follows it in Spotify.
 * <ul>
 *   <li>reassign: a new playlist is created in the new account on the next write (done right away)</li>
 *   <li>adopt: an existing playlist of an account (e.g. one Bluegrass Today already maintains) takes over;
 *       its name, description and content are overwritten from then on</li>
 * </ul>
 * Optionally the old playlist is removed from the old owner's library (Spotify's "delete").
 */
@Service
public class PlaylistOwnership {

    private static final Logger log = LoggerFactory.getLogger(PlaylistOwnership.class);

    /** What happened, as one line for the flash message. */
    public record Result(boolean ok, String message) {
    }

    private final PlaylistRepository repo;
    private final PlaylistWriter writer;
    private final SpotifyService spotify;
    private final SpotifyApi api;

    public PlaylistOwnership(PlaylistRepository repo, PlaylistWriter writer, SpotifyService spotify, SpotifyApi api) {
        this.repo = repo;
        this.writer = writer;
        this.spotify = spotify;
        this.api = api;
    }

    public Result reassign(long targetId, long newAccountId, boolean removeOld) {
        Target t = target(targetId);
        SpotifyAccount account = account(newAccountId);
        if (Objects.equals(t.accountId(), newAccountId) && t.externalId() != null) {
            return new Result(true, t.chartName() + ": already belongs to " + account.displayNameOrId() + ".");
        }
        String removed = removeOld ? removeOld(t, null) : "";
        repo.assign(targetId, newAccountId, null);
        log.info("Playlist {} reassigned to account {}", t.chartName(), account.displayNameOrId());
        return afterChange(t, account, "new in account " + account.displayNameOrId(), removed);
    }

    public Result adopt(long targetId, String link, long accountId, boolean removeOld) {
        Target t = target(targetId);
        SpotifyAccount account = account(accountId);
        String playlistId = SpotifyLinks.playlistId(link).orElse(null);
        if (playlistId == null) {
            return new Result(false, "No Spotify playlist link recognized (expected: https://open.spotify.com/playlist/…)");
        }
        PlaylistInfo info;
        try {
            info = api.playlist(spotify.accessToken(accountId), playlistId);
        } catch (RuntimeException e) {
            return new Result(false, "Playlist not readable: " + e.getMessage());
        }
        if (!account.spotifyUserId().equals(info.ownerId())) {
            return new Result(false, "\"" + info.name() + "\" belongs to " + info.ownerId() + ", not "
                    + account.displayNameOrId() + " – only the owner can change it.");
        }
        String removed = removeOld && !playlistId.equals(t.externalId()) ? removeOld(t, playlistId) : "";
        repo.assign(targetId, accountId, playlistId);
        log.info("Playlist {} adopted: {} of account {}", t.chartName(), playlistId, account.displayNameOrId());
        return afterChange(t, account, "adopts \"" + info.name() + "\" of " + account.displayNameOrId(), removed);
    }

    /** Write right away, so the result is visible in Spotify immediately. */
    private Result afterChange(Target t, SpotifyAccount account, String what, String removed) {
        PlaylistWriter.ChartResult r = writer.writeChart(t.chartId());
        boolean ok = r.outcome() != PlaylistWriter.Outcome.FAILED;
        return new Result(ok, t.chartName() + " " + what + removed + " · " + r.text());
    }

    private String removeOld(Target t, String keepId) {
        if (t.externalId() == null || t.accountId() == null || t.externalId().equals(keepId)) {
            return "";
        }
        try {
            api.removePlaylistFromLibrary(spotify.accessToken(t.accountId()), t.externalId());
            return " · old playlist of " + t.accountName() + " removed";
        } catch (RuntimeException e) {
            log.warn("Removing old playlist {} of {} failed", t.externalId(), t.accountName(), e);
            return " · old playlist could not be removed (" + e.getMessage() + ")";
        }
    }

    private Target target(long targetId) {
        return repo.targetById(targetId)
                .orElseThrow(() -> new IllegalStateException("Playlist target " + targetId + " does not exist"));
    }

    private SpotifyAccount account(long accountId) {
        return spotify.account(accountId)
                .orElseThrow(() -> new IllegalStateException("Spotify account " + accountId + " does not exist (any more)"));
    }
}
