package ch.chris.chartlists.match;

import java.text.Normalizer.Form;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Leitet aus Artist/Titel eines Chart-Eintrags zwei Dinge ab:
 * <ul>
 *   <li><b>Schluessel</b> ({@link #keyArtist}, {@link #keyTitle}): stark normalisiert, nur fuer die
 *       Wiedererkennung "dieselbe Suchbasis" ueber Wochen und Charts. Nie aendern, ohne die
 *       bestehenden SEARCH_BASIS-Schluessel zu migrieren!</li>
 *   <li><b>Suchbegriffe</b> ({@link #searchArtist}, {@link #searchTitle}): lesbar bereinigt,
 *       Ausgangspunkt der Suche; spaeter von Hand korrigierbar.</li>
 * </ul>
 */
public final class Normalizer {

    /** [BG], [Gospel] usw. - Markierungen von Bluegrass Today */
    private static final Pattern BRACKET_TAG = Pattern.compile("\\[[^\\]]*]");
    /** (feat. X), (featuring X), (with X) im Titel */
    private static final Pattern FEAT_PAREN = Pattern.compile("\\((?:feat\\.?|featuring|ft\\.?|with)\\s[^)]*\\)",
            Pattern.CASE_INSENSITIVE);
    /** "/ Featuring X" oder " feat. X" ohne Klammern am Ende */
    private static final Pattern FEAT_TAIL = Pattern.compile("\\s*(?:/\\s*)?(?:feat\\.?|featuring|ft\\.)\\s.*$",
            Pattern.CASE_INSENSITIVE);
    /** Gaeste beim Artist: "X w/ Y", "X featuring Y", "X with Y", "X (A, B, C)" */
    private static final Pattern ARTIST_GUESTS = Pattern.compile(
            "\\s+(?:w/\\s*|(?:with|featuring|feat\\.?|ft\\.)\\s).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PARENS = Pattern.compile("\\([^)]*\\)");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9 ]");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private Normalizer() {
    }

    // ---- Suchbegriffe (lesbar) -------------------------------------------------

    /** Titel ohne [BG]-Tags und Featuring-Zusaetze, Gross-/Kleinschreibung bleibt. */
    public static String searchTitle(String title) {
        String t = BRACKET_TAG.matcher(title).replaceAll(" ");
        t = FEAT_PAREN.matcher(t).replaceAll(" ");
        t = FEAT_TAIL.matcher(t).replaceAll("");
        return collapse(t);
    }

    /** Hauptartist: ohne Gaeste (w/, featuring) und ohne Klammerzusatz. "&" bleibt (Dailey &amp; Vincent). */
    public static String searchArtist(String artist) {
        String a = PARENS.matcher(artist).replaceAll(" ");
        a = ARTIST_GUESTS.matcher(collapse(a)).replaceAll("");
        return collapse(a);
    }

    // ---- Schluessel (Vergleich) ------------------------------------------------

    public static String keyArtist(String artist) {
        return key(searchArtist(artist));
    }

    public static String keyTitle(String title) {
        return key(searchTitle(title));
    }

    /** Kleinbuchstaben, ohne Akzente, "&" = "and", nur a-z0-9, ein fuehrendes "the" entfernt. */
    public static String key(String s) {
        String k = java.text.Normalizer.normalize(s, Form.NFD);
        k = DIACRITICS.matcher(k).replaceAll("");
        k = k.toLowerCase(Locale.ROOT)
                .replace("&", " and ")
                .replace("'", "")
                .replace("’", "");
        k = NON_ALNUM.matcher(k).replaceAll(" ");
        k = collapse(k);
        if (k.startsWith("the ")) {
            k = k.substring(4);
        }
        return k;
    }

    private static String collapse(String s) {
        return SPACES.matcher(s).replaceAll(" ").trim();
    }

}
