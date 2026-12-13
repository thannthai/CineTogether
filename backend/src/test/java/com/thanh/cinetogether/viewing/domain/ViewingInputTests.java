package com.thanh.cinetogether.viewing.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// What a player may tell about a viewing, and when a viewing counts as a view of the movie.
class ViewingInputTests {

    private static ViewingInput valid(int seconds, int sessionSeconds) {
        return ViewingInput.validated("kkphim", "ao-ashi", "Ao Ashi", "Aoashi", "https://img.example/p.jpg", seconds, sessionSeconds);
    }

    @Test
    void aValidInputIsKept() {
        ViewingInput input = valid(10, 45);

        assertThat(input.providerKey()).isEqualTo("kkphim");
        assertThat(input.movieId()).isEqualTo("ao-ashi");
        assertThat(input.title()).isEqualTo("Ao Ashi");
        assertThat(input.originalTitle()).isEqualTo("Aoashi");
        assertThat(input.posterUrl()).isEqualTo("https://img.example/p.jpg");
        assertThat(input.seconds()).isEqualTo(10);
        assertThat(input.sessionSeconds()).isEqualTo(45);
    }

    @Test
    void theSecondsMustNotBeNegativeOrAbsurd() {
        assertThatThrownBy(() -> valid(-1, 10)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> valid(10, -1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> valid(10, 86_401)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> valid(86_401, 10)).isInstanceOf(InvalidViewingException.class);
        assertThat(valid(0, 0).seconds()).isZero();
    }

    @Test
    void theIdsAndTheTitleAreRequiredAndLimited() {
        assertThatThrownBy(() -> ViewingInput.validated(" ", "m", "T", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", null, "T", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p".repeat(51), "m", "T", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m".repeat(256), "T", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "x".repeat(301), null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "T", "x".repeat(301), null, 1, 1)).isInstanceOf(InvalidViewingException.class);
    }

    @Test
    void textsAreTrimmedAndControlCharactersAreRefused() {
        ViewingInput input = ViewingInput.validated("p", "m", "  Tên phim ", "  ", null, 1, 1);
        assertThat(input.title()).isEqualTo("Tên phim");
        assertThat(input.originalTitle()).isNull();
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "Hai\ndòng", null, null, 1, 1)).isInstanceOf(InvalidViewingException.class);
    }

    @Test
    void onlyAnHttpsPosterIsAccepted() {
        for (String bad : new String[] { "http://img.example/p.jpg", "javascript:alert(1)", "data:image/png;base64,AAAA", "//img.example/p.jpg",
                "not a url", "https://img.example/" + "a".repeat(1000) }) {
            assertThatThrownBy(() -> ViewingInput.validated("p", "m", "T", null, bad, 1, 1)).as(bad).isInstanceOf(InvalidViewingException.class);
        }
        assertThat(ViewingInput.validated("p", "m", "T", null, null, 1, 1).posterUrl()).isNull();
    }

    // The year and the type of the movie are shown with it in the list of the most watched.
    @Test
    void theYearAndTheTypeAreKeptWhenTheyAreGiven() {
        ViewingInput input = ViewingInput.validated("p", "m", "T", null, null, 2019, "SERIES", 1, 1);

        assertThat(input.releaseYear()).isEqualTo(2019);
        assertThat(input.type()).isEqualTo("SERIES");
        assertThat(ViewingInput.validated("p", "m", "T", null, null, null, null, 1, 1).releaseYear()).isNull();
        assertThat(ViewingInput.validated("p", "m", "T", null, null, null, " ", 1, 1).type()).isNull();
    }

    @Test
    void aYearOrATypeThatMakesNoSenseIsRefused() {
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "T", null, null, 1899, "MOVIE", 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "T", null, null, 2101, "MOVIE", 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThatThrownBy(() -> ViewingInput.validated("p", "m", "T", null, null, 2019, "SHOW", 1, 1)).isInstanceOf(InvalidViewingException.class);
        assertThat(ViewingInput.validated("p", "m", "T", null, null, 1900, "MOVIE", 1, 1).releaseYear()).isEqualTo(1900);
        assertThat(ViewingInput.validated("p", "m", "T", null, null, 2100, "MOVIE", 1, 1).releaseYear()).isEqualTo(2100);
    }

    // The movie counts as seen once the player has really played it for half a minute in this viewing.
    @Test
    void aViewingCountsAsAViewAfterThirtySecondsOfPlay() {
        assertThat(valid(10, 29).countsAsView()).isFalse();
        assertThat(valid(10, 30).countsAsView()).isTrue();
        assertThat(valid(10, 600).countsAsView()).isTrue();
    }

}
