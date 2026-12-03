package ch.chris.chartlists.web;

import ch.chris.chartlists.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ohne SPOTIFY_CLIENT_ID/SECRET: klarer Hinweis, kein Verbinden-Button, connect leitet zurueck. */
@SpringBootTest(properties = {"app.spotify.client-id=", "app.spotify.client-secret="})
@AutoConfigureMockMvc
class SpotifyNotConfiguredIT extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    void pageShowsNotConfigured() throws Exception {
        mvc.perform(get("/spotify"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("nicht konfiguriert")))
                .andExpect(content().string(not(containsString("Mit Spotify verbinden"))));
    }

    @Test
    void connectRedirectsBackWithError() throws Exception {
        mvc.perform(get("/spotify/connect"))
                .andExpect(redirectedUrl("/spotify"))
                .andExpect(flash().attributeExists("error"));
    }

}
