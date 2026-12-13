package com.thanh.cinetogether.watchprogress.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// Continue watching (FR-MOV-06): what is worth remembering, and what a client may send.
class ProgressRulesTests {

    private static final long MINUTE = 60_000;

    // ---- what is worth remembering ----

    @Test
    void theFirstSecondsAreNotWorthRemembering() {
        assertThat(ProgressRules.decide(0, 25 * MINUTE)).isEqualTo(ProgressRules.Decision.IGNORE);
        assertThat(ProgressRules.decide(29_999, 25 * MINUTE)).isEqualTo(ProgressRules.Decision.IGNORE);
    }

    @Test
    void thirtySecondsIn_itIsSaved() {
        assertThat(ProgressRules.decide(30_000, 25 * MINUTE)).isEqualTo(ProgressRules.Decision.SAVE);
        assertThat(ProgressRules.decide(10 * MINUTE, 25 * MINUTE)).isEqualTo(ProgressRules.Decision.SAVE);
    }

    @Test
    void ninetyFivePercentIsTheEnd() {
        long duration = 100 * MINUTE;
        assertThat(ProgressRules.decide(94 * MINUTE + 59_000, duration)).isEqualTo(ProgressRules.Decision.SAVE);
        assertThat(ProgressRules.decide(95 * MINUTE, duration)).isEqualTo(ProgressRules.Decision.FINISHED);
        assertThat(ProgressRules.decide(duration, duration)).isEqualTo(ProgressRules.Decision.FINISHED);
    }

    // A very short video: the first thirty seconds rule must not make it impossible to finish.
    @Test
    void aVideoShorterThanThirtySecondsIsFinishedAtItsEnd() {
        assertThat(ProgressRules.decide(10_000, 20_000)).isEqualTo(ProgressRules.Decision.IGNORE);
        assertThat(ProgressRules.decide(19_500, 20_000)).isEqualTo(ProgressRules.Decision.FINISHED);
    }

    // ---- what a client may send ----

    private static ProgressInput valid(long position, long duration) {
        return ProgressInput.validated("kkphim", "ao-ashi", "tap-2", position, duration, "Ao Ashi", "Aoashi", "https://img.example/p.jpg", "Tập 2");
    }

    @Test
    void aValidInputIsKept() {
        ProgressInput input = valid(3 * MINUTE, 25 * MINUTE);

        assertThat(input.providerKey()).isEqualTo("kkphim");
        assertThat(input.movieId()).isEqualTo("ao-ashi");
        assertThat(input.episodeId()).isEqualTo("tap-2");
        assertThat(input.positionMs()).isEqualTo(3 * MINUTE);
        assertThat(input.durationMs()).isEqualTo(25 * MINUTE);
        assertThat(input.title()).isEqualTo("Ao Ashi");
        assertThat(input.originalTitle()).isEqualTo("Aoashi");
        assertThat(input.posterUrl()).isEqualTo("https://img.example/p.jpg");
        assertThat(input.episodeTitle()).isEqualTo("Tập 2");
    }

    @Test
    void aDurationMustBePositiveAndAtMostADay() {
        assertThatThrownBy(() -> valid(0, 0)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> valid(0, -5)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> valid(0, 24 * 60 * MINUTE + 1)).isInstanceOf(InvalidProgressException.class);
        assertThat(valid(0, 24 * 60 * MINUTE).durationMs()).isEqualTo(24 * 60 * MINUTE);
    }

    @Test
    void aPositionCannotBeNegative() {
        assertThatThrownBy(() -> valid(-1, 25 * MINUTE)).isInstanceOf(InvalidProgressException.class);
    }

    // A player can report a position a moment past the end; a position far past it is a bug of the client.
    @Test
    void aPositionJustPastTheEndIsPulledBackAndOneFarPastItIsRefused() {
        assertThat(valid(25 * MINUTE + 4_000, 25 * MINUTE).positionMs()).isEqualTo(25 * MINUTE);
        assertThatThrownBy(() -> valid(25 * MINUTE + 6_000, 25 * MINUTE)).isInstanceOf(InvalidProgressException.class);
    }

    @Test
    void theIdsAndTheTitleAreRequired() {
        assertThatThrownBy(() -> ProgressInput.validated(" ", "m", "e", 0, MINUTE, "T", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "", "e", 0, MINUTE, "T", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", null, 0, MINUTE, "T", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "  ", null, null, null)).isInstanceOf(InvalidProgressException.class);
    }

    @Test
    void textsAreTrimmedAndLimited() {
        ProgressInput input = ProgressInput.validated("p", "m", "e", 0, MINUTE, "  Tên phim  ", "  ", null, "");
        assertThat(input.title()).isEqualTo("Tên phim");
        assertThat(input.originalTitle()).isNull();
        assertThat(input.episodeTitle()).isNull();

        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "x".repeat(301), null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "T", "x".repeat(301), null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "T", null, null, "x".repeat(201))).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p".repeat(51), "m", "e", 0, MINUTE, "T", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m".repeat(256), "e", 0, MINUTE, "T", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThat(ProgressInput.validated("p", "m", "e", 0, MINUTE, "x".repeat(300), null, null, null).title()).hasSize(300);
    }

    @Test
    void controlCharactersAreRefused() {
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "Hai\ndòng", null, null, null)).isInstanceOf(InvalidProgressException.class);
        assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "T\u0000", null, null, null)).isInstanceOf(InvalidProgressException.class);
    }

    // The poster is shown as an image to its owner only, but it is still a link the client chose: only https, and no scheme that runs code.
    @Test
    void onlyAnHttpsPosterIsAccepted() {
        for (String bad : new String[] { "http://img.example/p.jpg", "javascript:alert(1)", "data:image/png;base64,AAAA", "//img.example/p.jpg",
                "https://", "not a url", "ftp://img.example/p.jpg", "https://img.example/" + "a".repeat(1000) }) {
            assertThatThrownBy(() -> ProgressInput.validated("p", "m", "e", 0, MINUTE, "T", null, bad, null)).as(bad)
                    .isInstanceOf(InvalidProgressException.class);
        }
        assertThat(ProgressInput.validated("p", "m", "e", 0, MINUTE, "T", null, null, null).posterUrl()).isNull();
        assertThat(ProgressInput.validated("p", "m", "e", 0, MINUTE, "T", null, " ", null).posterUrl()).isNull();
    }

}
