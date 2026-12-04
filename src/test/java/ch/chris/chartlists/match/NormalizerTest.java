package ch.chris.chartlists.match;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Faelle aus den echten Bluegrass-Today-Charts vom 27.11.2026. */
class NormalizerTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "Typhoon (featuring Dudley Connell)        | Typhoon",
            "Uncle Herschel (feat. Sierra Hull, Ronnie McCoury) | Uncle Herschel",
            "Pearl Hart [BG]                           | Pearl Hart",
            "Old Time Church / Featuring The Isaacs    | Old Time Church",
            "Memories I Ain't Missing                  | Memories I Ain't Missing"
    })
    void searchTitleRemovesTagsAndFeaturing(String in, String expected) {
        assertThat(Normalizer.searchTitle(in)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "Rock Hearts w/Rhonda Vincent                          | Rock Hearts",
            "Jason Carter And Michael Cleveland w/John Cowan       | Jason Carter And Michael Cleveland",
            "Farayi (feat. The SteelDrivers)                       | Farayi",
            "Dolly Parton & The First Ladies of Bluegrass (Alison Brown, Becky Buller) | Dolly Parton & The First Ladies of Bluegrass",
            "Dailey & Vincent                                      | Dailey & Vincent"
    })
    void searchArtistRemovesGuests(String in, String expected) {
        assertThat(Normalizer.searchArtist(in)).isEqualTo(expected);
    }

    @Test
    void keyUnifiesSpellingVariants() {
        assertThat(Normalizer.keyArtist("Travelin' McCoury's"))
                .isEqualTo(Normalizer.keyArtist("The Travelin' McCourys"))
                .isEqualTo("travelin mccourys");
        assertThat(Normalizer.keyArtist("Kenny & Amanda Smith")).isEqualTo("kenny and amanda smith");
        assertThat(Normalizer.keyTitle("Typhoon (featuring Dudley Connell)")).isEqualTo(Normalizer.keyTitle("Typhoon"));
        assertThat(Normalizer.key("Café Ñandú")).isEqualTo("cafe nandu");
    }

}
