package ch.chris.chartlists.web;

import ch.chris.chartlists.match.MatchRepository.MatchRow;
import ch.chris.chartlists.match.MatchRepository.ResultRow;
import ch.chris.chartlists.match.MatchRepository.SearchRow;
import ch.chris.chartlists.match.MatchService.Level;

import java.util.List;
import java.util.Locale;

/** Anzeige-Modell: Such-Ergebnis und gueltiger Match eines Chart-Eintrags in einem Dienst. */
public record EntryMatch(Level level, SearchRow search, MatchRow match, String trackUrlTemplate) {

    /** Status-Text fuer die Anzeige, null = noch kein Match. */
    public String statusLabel() {
        if (match == null) {
            return null;
        }
        return switch (match.status()) {
            case AUTO -> "✔︎ auto";
            case APPROVED -> "✔︎ bestätigt";
            case MANUAL_LINK -> "✔︎ Link";
            case OPEN -> "⏳ offen";
            case ERROR -> "⚠️ Fehler";
        };
    }

    public String statusCss() {
        return match != null && match.status().valid() ? "match-status match-status-valid" : "match-status match-status-open";
    }

    /** Der gueltige Match zeigt auf einen anderen Track als der beste Treffer der letzten Suche. */
    public boolean matchDiffersFromBest() {
        return match != null && match.externalId() != null
                && (best() == null || !match.externalId().equals(best().externalId()));
    }

    public String levelCss() {
        return switch (level) {
            case SURE -> "match-sure";
            case UNCERTAIN -> "match-uncertain";
            case NONE, ERROR -> "match-none";
            case NOT_SEARCHED -> "muted";
        };
    }

    public String levelIcon() {
        return switch (level) {
            case SURE -> "🟢";
            case UNCERTAIN -> "🟡";
            case NONE -> "🔴";
            case ERROR -> "⚠️";
            case NOT_SEARCHED -> "–";
        };
    }

    public ResultRow best() {
        return search == null || search.results().isEmpty() ? null : search.results().get(0);
    }

    public List<ResultRow> others() {
        return search == null || search.results().size() <= 1
                ? List.of() : search.results().subList(1, search.results().size());
    }

    public String url(String externalId) {
        return trackUrlTemplate.replace("{id}", externalId);
    }

    /** Fuer Templates (Thymeleaf 3.1 erlaubt kein T(...)). */
    public String fmtScore(double s) {
        return score(s);
    }

    public String fmtYear(String releaseDate) {
        return year(releaseDate);
    }

    public static String score(double s) {
        return String.format(Locale.ROOT, "%.2f", s);
    }

    public static String year(String releaseDate) {
        return releaseDate == null || releaseDate.length() < 4 ? "" : releaseDate.substring(0, 4);
    }

}
