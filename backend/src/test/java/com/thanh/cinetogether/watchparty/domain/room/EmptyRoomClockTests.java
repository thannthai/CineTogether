package com.thanh.cinetogether.watchparty.domain.room;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

// Rules: docs/design/watch-party.md §3 (a new room starts empty) and §7.4, step 3; requirements FR-ROOM-11.
class EmptyRoomClockTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");
    private static final Instant TEN_MINUTES_AGO = NOW.minusSeconds(600);

    @Test
    void whenSomeoneIsConnectedTheClockIsNotRunning() {
        assertThat(EmptyRoomClock.next(TEN_MINUTES_AGO, true, NOW)).isNull();
        assertThat(EmptyRoomClock.next(null, true, NOW)).isNull();
    }

    @Test
    void whenTheRoomJustBecameEmptyTheClockStartsNow() {
        assertThat(EmptyRoomClock.next(null, false, NOW)).isEqualTo(NOW);
    }

    // The 15 minutes count from the first moment of emptiness: another operation on an empty room must not restart them.
    @Test
    void whileTheRoomStaysEmptyTheClockKeepsItsStart() {
        assertThat(EmptyRoomClock.next(TEN_MINUTES_AGO, false, NOW)).isEqualTo(TEN_MINUTES_AGO);
    }

}
