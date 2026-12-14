package com.thanh.cinetogether.watchparty.domain.playback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand.Action;

// Rules: docs/design/watch-party.md §6.2 and §6.4, api.md §3.3 (PLAYBACK_COMMAND).
class PlaybackRulesTests {

    private static final Instant T0 = Instant.parse("2026-12-11T10:00:00Z");
    private static final MovieSelection MOVIE = new MovieSelection("kkphim", "movie-1", "ep-1");
    private static final MovieSelection OTHER = new MovieSelection("kkphim", "movie-2", null);

    private static PlaybackState paused(long positionMs, long version) {
        return new PlaybackState(MOVIE, PlaybackStatus.PAUSED, positionMs, T0, version);
    }

    private static PlaybackState playing(long positionMs, long version) {
        return new PlaybackState(MOVIE, PlaybackStatus.PLAYING, positionMs, T0, version);
    }

    private static PlaybackCommand command(Action action, long expectedVersion) {
        return new PlaybackCommand(action, expectedVersion, null, null);
    }

    // ---- the expected position ----

    @Test
    void aPausedPlaybackStaysWhereItIs() {
        assertThat(paused(5_000, 1).expectedPositionMs(T0.plusSeconds(30))).isEqualTo(5_000);
    }

    // Data that is already out of range (stored before the limit existed) must not overflow into a negative position as time goes by.
    @Test
    void theExpectedPositionNeverOverflowsOrPassesTheLimit() {
        long limit = PlaybackState.MAX_POSITION_MS;

        assertThat(playing(Long.MAX_VALUE - 10, 1).expectedPositionMs(T0.plusSeconds(30))).isEqualTo(limit);
        assertThat(playing(limit, 1).expectedPositionMs(T0.plusSeconds(30))).isEqualTo(limit);
        assertThat(playing(5_000, 1).expectedPositionMs(T0.plusSeconds(30))).isEqualTo(35_000);
    }

    @Test
    void aPlayingPlaybackMovesOnWithTheClock() {
        assertThat(playing(5_000, 1).expectedPositionMs(T0.plusSeconds(30))).isEqualTo(35_000);
    }

    // A clock a little behind the reference never sends the playback backwards.
    @Test
    void aTimeBeforeTheReferenceDoesNotMoveItBack() {
        assertThat(playing(5_000, 1).expectedPositionMs(T0.minusSeconds(2))).isEqualTo(5_000);
    }

    // ---- play and pause ----

    @Test
    void playResumesFromTheCurrentPositionAndRaisesTheVersionByOne() {
        PlaybackState next = PlaybackRules.apply(paused(5_000, 3), command(Action.PLAY, 3), T0.plusSeconds(10));

        assertThat(next.status()).isEqualTo(PlaybackStatus.PLAYING);
        assertThat(next.positionMs()).isEqualTo(5_000);
        assertThat(next.referenceAt()).isEqualTo(T0.plusSeconds(10));
        assertThat(next.version()).isEqualTo(4);
        assertThat(next.selection()).isEqualTo(MOVIE);
    }

    // Pausing keeps the place reached: the position is worked out as of the moment of the command.
    @Test
    void pauseKeepsThePlaceThePlaybackHadReached() {
        PlaybackState next = PlaybackRules.apply(playing(5_000, 3), command(Action.PAUSE, 3), T0.plusSeconds(20));

        assertThat(next.status()).isEqualTo(PlaybackStatus.PAUSED);
        assertThat(next.positionMs()).isEqualTo(25_000);
        assertThat(next.referenceAt()).isEqualTo(T0.plusSeconds(20));
        assertThat(next.version()).isEqualTo(4);
    }

    // Playing while already playing is not an error: the position is re-anchored, no time is lost.
    @Test
    void playWhileAlreadyPlayingKeepsThePlaceAndStillCountsAsOneChange() {
        PlaybackState next = PlaybackRules.apply(playing(5_000, 3), command(Action.PLAY, 3), T0.plusSeconds(20));

        assertThat(next.status()).isEqualTo(PlaybackStatus.PLAYING);
        assertThat(next.positionMs()).isEqualTo(25_000);
        assertThat(next.version()).isEqualTo(4);
    }

    @Test
    void playNeedsAMovie() {
        PlaybackState nothingChosen = new PlaybackState(null, PlaybackStatus.PAUSED, 0, T0, 0);

        assertThatThrownBy(() -> PlaybackRules.apply(nothingChosen, command(Action.PLAY, 0), T0))
                .isInstanceOf(InvalidPlaybackCommandException.class);
    }

    // ---- seek ----

    @Test
    void seekMovesThePositionAndKeepsTheStatus() {
        PlaybackState next = PlaybackRules.apply(playing(5_000, 3),
                new PlaybackCommand(Action.SEEK, 3, null, 90_000L), T0.plusSeconds(20));

        assertThat(next.status()).isEqualTo(PlaybackStatus.PLAYING);
        assertThat(next.positionMs()).isEqualTo(90_000);
        assertThat(next.referenceAt()).isEqualTo(T0.plusSeconds(20));
        assertThat(next.version()).isEqualTo(4);
    }

    @Test
    void seekNeedsAPositionOfZeroOrMore() {
        assertThatThrownBy(() -> PlaybackRules.apply(paused(0, 1), new PlaybackCommand(Action.SEEK, 1, null, null), T0))
                .isInstanceOf(InvalidPlaybackCommandException.class);
        assertThatThrownBy(() -> PlaybackRules.apply(paused(0, 1), new PlaybackCommand(Action.SEEK, 1, null, -1L), T0))
                .isInstanceOf(InvalidPlaybackCommandException.class);
    }

    // A position nobody can reach in a movie: a client that sends it is wrong or hostile, and a huge value would overflow the position as
    // time passes (the database column is a signed 64 bit number).
    @Test
    void seekPastTheLimitIsRefusedAndTheLimitItselfIsAllowed() {
        long limit = PlaybackState.MAX_POSITION_MS;

        assertThat(PlaybackRules.apply(paused(0, 1), new PlaybackCommand(Action.SEEK, 1, null, limit), T0).positionMs()).isEqualTo(limit);
        for (long tooFar : new long[] {limit + 1, Long.MAX_VALUE - 1_000, Long.MAX_VALUE}) {
            assertThatThrownBy(() -> PlaybackRules.apply(paused(0, 1), new PlaybackCommand(Action.SEEK, 1, null, tooFar), T0))
                    .isInstanceOf(InvalidPlaybackCommandException.class);
        }
    }

    @Test
    void seekToZeroIsAllowed() {
        PlaybackState next = PlaybackRules.apply(paused(8_000, 1), new PlaybackCommand(Action.SEEK, 1, null, 0L), T0);

        assertThat(next.positionMs()).isZero();
    }

    @Test
    void seekNeedsAMovie() {
        PlaybackState nothingChosen = new PlaybackState(null, PlaybackStatus.PAUSED, 0, T0, 0);

        assertThatThrownBy(() -> PlaybackRules.apply(nothingChosen, new PlaybackCommand(Action.SEEK, 0, null, 10L), T0))
                .isInstanceOf(InvalidPlaybackCommandException.class);
    }

    // ---- select ----

    // Changing the content starts again: paused at zero, whatever was playing before.
    @Test
    void selectChangesTheMovieAndStartsPausedAtTheBeginning() {
        PlaybackState next = PlaybackRules.apply(playing(70_000, 5),
                new PlaybackCommand(Action.SELECT, 5, OTHER, null), T0.plusSeconds(3));

        assertThat(next.selection()).isEqualTo(OTHER);
        assertThat(next.status()).isEqualTo(PlaybackStatus.PAUSED);
        assertThat(next.positionMs()).isZero();
        assertThat(next.referenceAt()).isEqualTo(T0.plusSeconds(3));
        assertThat(next.version()).isEqualTo(6);
    }

    @Test
    void selectWorksWhenNothingWasChosenYet() {
        PlaybackState nothingChosen = new PlaybackState(null, PlaybackStatus.PAUSED, 0, T0, 0);

        PlaybackState next = PlaybackRules.apply(nothingChosen, new PlaybackCommand(Action.SELECT, 0, MOVIE, null), T0);

        assertThat(next.selection()).isEqualTo(MOVIE);
        assertThat(next.version()).isEqualTo(1);
    }

    @Test
    void selectNeedsASelection() {
        assertThatThrownBy(() -> PlaybackRules.apply(paused(0, 1), command(Action.SELECT, 1), T0))
                .isInstanceOf(InvalidPlaybackCommandException.class);
    }

    // ---- the version ----

    // An older command is refused and says which version the room is at, so the client can resynchronize.
    @Test
    void aCommandForAnOlderVersionIsRefusedWithTheCurrentVersion() {
        assertThatThrownBy(() -> PlaybackRules.apply(playing(0, 7), command(Action.PAUSE, 6), T0))
                .isInstanceOfSatisfying(StalePlaybackVersionException.class, e -> assertThat(e.getCurrentVersion()).isEqualTo(7));
    }

    // A version from the future is just as wrong: the client is out of step with the room.
    @Test
    void aCommandForANewerVersionIsRefusedToo() {
        assertThatThrownBy(() -> PlaybackRules.apply(playing(0, 7), command(Action.PAUSE, 9), T0))
                .isInstanceOf(StalePlaybackVersionException.class);
    }

    // The version is checked before anything else, so a stale command never reports a second problem.
    @Test
    void theVersionIsCheckedBeforeTheCommandItself() {
        assertThatThrownBy(() -> PlaybackRules.apply(paused(0, 4), new PlaybackCommand(Action.SEEK, 3, null, -5L), T0))
                .isInstanceOf(StalePlaybackVersionException.class);
    }

}
