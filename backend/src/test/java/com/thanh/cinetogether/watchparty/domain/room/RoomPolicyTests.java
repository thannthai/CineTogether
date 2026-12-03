package com.thanh.cinetogether.watchparty.domain.room;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

// Rules: docs/design/watch-party.md §3 and §7.4, requirements BR-ROOM-05 and BR-ROOM-06.
class RoomPolicyTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");
    private static final RoomPolicy POLICY = RoomPolicy.standard();

    @Test
    void aRoomHoldsSixMembers() {
        assertThat(POLICY.capacity()).isEqualTo(6);
    }

    @Test
    void aRoomExpiresFourHoursAfterItWasCreated() {
        assertThat(POLICY.expiresAt(NOW)).isEqualTo(NOW.plus(Duration.ofHours(4)));
    }

    @Test
    void aReservationLastsThirtySeconds() {
        assertThat(POLICY.reconnectDeadline(NOW)).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    void anEmptyRoomIsClosedFifteenMinutesAfterItBecameEmpty() {
        assertThat(POLICY.emptyDeadline(NOW)).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void aRoomWithinBothDeadlinesHasNotExpired() {
        Instant expiresAt = NOW.plusSeconds(3600);
        Instant emptySince = NOW.minusSeconds(60);

        assertThat(POLICY.expiredReason(expiresAt, emptySince, NOW)).isEmpty();
    }

    // emptySince is null while somebody is connected, so the empty-room clock is not running.
    @Test
    void aRoomWithSomeoneConnectedNeverHitsTheEmptyTimeout() {
        Instant expiresAt = NOW.plusSeconds(3600);

        assertThat(POLICY.expiredReason(expiresAt, null, NOW)).isEmpty();
    }

    @Test
    void theMaximumLifetimeEndsTheRoom() {
        Instant expiresAt = NOW.minusSeconds(1);

        assertThat(POLICY.expiredReason(expiresAt, null, NOW)).contains(EndReason.MAX_LIFETIME);
    }

    @Test
    void fifteenMinutesWithoutAnyoneEndsTheRoom() {
        Instant expiresAt = NOW.plusSeconds(3600);
        Instant emptySince = NOW.minus(Duration.ofMinutes(15)).minusSeconds(1);

        assertThat(POLICY.expiredReason(expiresAt, emptySince, NOW)).contains(EndReason.EMPTY_TIMEOUT);
    }

    // As with a reservation, the deadline itself is already over.
    @Test
    void aDeadlineReachedExactlyNowCountsAsPassed() {
        assertThat(POLICY.expiredReason(NOW, null, NOW)).contains(EndReason.MAX_LIFETIME);
        assertThat(POLICY.expiredReason(NOW.plusSeconds(3600), NOW.minus(Duration.ofMinutes(15)), NOW))
                .contains(EndReason.EMPTY_TIMEOUT);
    }

    // When both are over, the earlier deadline gives the reason.
    @Test
    void whenBothDeadlinesPassedTheEarlierOneGivesTheReason() {
        Instant emptyDeadlineFirst = NOW.minusSeconds(100);
        Instant emptySince = emptyDeadlineFirst.minus(Duration.ofMinutes(15));
        Instant expiresAfterThat = NOW.minusSeconds(10);

        assertThat(POLICY.expiredReason(expiresAfterThat, emptySince, NOW)).contains(EndReason.EMPTY_TIMEOUT);

        Instant expiresFirst = NOW.minusSeconds(200);
        assertThat(POLICY.expiredReason(expiresFirst, emptySince, NOW)).contains(EndReason.MAX_LIFETIME);
    }

    @Test
    void onATieTheMaximumLifetimeIsTheReason() {
        Instant expiresAt = NOW.minusSeconds(60);
        Instant emptySince = expiresAt.minus(Duration.ofMinutes(15));

        assertThat(POLICY.expiredReason(expiresAt, emptySince, NOW)).contains(EndReason.MAX_LIFETIME);
    }

}
