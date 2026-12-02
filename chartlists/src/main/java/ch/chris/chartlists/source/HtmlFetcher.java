package ch.chris.chartlists.source;

import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Laedt eine Seite als HTML-String. Eigene Klasse, damit Tests sie durch eine Fixture ersetzen koennen. */
@Component
public class HtmlFetcher {

    private static final String USER_AGENT =
            "Mozilla/5.0 (compatible; chartlists/0.1; +https://playlists.comprarli.com)";
    private static final int TIMEOUT_MS = 20_000;

    public String fetch(String url) {
        try {
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(USER_AGENT)
                    .timeout(TIMEOUT_MS)
                    .followRedirects(true)
                    .execute();
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException("Abruf fehlgeschlagen: " + url + " (" + e.getMessage() + ")", e);
        }
    }

}
