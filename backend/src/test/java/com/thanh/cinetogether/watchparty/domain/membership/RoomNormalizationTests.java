package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// Rules: docs/design/watch-party.md §2.3, §5.2 and §7.4 (step 2), requirements FR-HOST-02, FR-HOST-03, FR-HOST-07.
class RoomNormalizationTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");
    private static final Instant EARLY = NOW.minusSeconds(3600);

    private static final UUID HOST = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID AN = UUID.fromString("00000000-0000-4000-8000-0000000000a2");
    private static final UUID LINH = UUID.fromString("00000000-0000-4000-8000-0000000000a3");

    private static MemberState connected(UUID user, Instant joinedAt) {
        return new MemberState(UUID.randomUUID(), user, MembershipStatus.CONNECTED, joinedAt, null);
    }

    private static MemberState disconnected(UUID user, Instant joinedAt, Instant deadline) {
        return new MemberState(UUID.randomUUID(), user, MembershipStatus.DISCONNECTED, joinedAt, deadline);
    }

    private static MemberState withStatus(UUID user, MembershipStatus status, Instant joinedAt) {
        return new MemberState(UUID.randomUUID(), user, status, joinedAt, null);
    }

    @Test
    void whenNothingHasRunOutNothingChanges() {
        var host = connected(HOST, EARLY);
        var an = disconnected(AN, EARLY.plusSeconds(10), NOW.plusSeconds(10));

        var result = RoomNormalization.of(HOST, List.of(host, an), NOW);

        assertThat(result.expiredMembershipIds()).isEmpty();
        assertThat(result.hostUserId()).isEqualTo(HOST);
        assertThat(result.hostChanged()).isFalse();
    }

    @Test
    void aReservationPastItsDeadlineIsExpiredAndOneWithinItIsKept() {
        var host = connected(HOST, EARLY);
        var late = disconnected(AN, EARLY, NOW.minusSeconds(1));
        var stillHeld = disconnected(LINH, EARLY, NOW.plusSeconds(1));

        var result = RoomNormalization.of(HOST, List.of(host, late, stillHeld), NOW);

        assertThat(result.expiredMembershipIds()).containsExactly(late.membershipId());
    }

    // As everywhere else, a deadline reached exactly now is already over.
    @Test
    void aReservationAtExactlyItsDeadlineIsExpired() {
        var host = connected(HOST, EARLY);
        var atDeadline = disconnected(AN, EARLY, NOW);

        assertThat(RoomNormalization.of(HOST, List.of(host, atDeadline), NOW).expiredMembershipIds())
                .containsExactly(atDeadline.membershipId());
    }

    @Test
    void onlyDisconnectedMembersCanExpire() {
        var host = connected(HOST, EARLY);
        var left = withStatus(AN, MembershipStatus.LEFT, EARLY);
        var removed = withStatus(LINH, MembershipStatus.REMOVED, EARLY);

        assertThat(RoomNormalization.of(HOST, List.of(host, left, removed), NOW).expiredMembershipIds()).isEmpty();
    }

    // FR-HOST-04: a Host who loses the connection keeps the room for the length of the reservation.
    @Test
    void aHostStillInHisReconnectGraceKeepsTheRoom() {
        var host = disconnected(HOST, EARLY, NOW.plusSeconds(20));
        var an = connected(AN, EARLY.plusSeconds(10));

        var result = RoomNormalization.of(HOST, List.of(host, an), NOW);

        assertThat(result.hostUserId()).isEqualTo(HOST);
        assertThat(result.hostChanged()).isFalse();
    }

    @Test
    void aHostWhoseReservationRanOutPassesTheRoomToTheEarliestJoinedConnectedMember() {
        var host = disconnected(HOST, EARLY, NOW.minusSeconds(5));
        var an = connected(AN, EARLY.plusSeconds(20));
        var linh = connected(LINH, EARLY.plusSeconds(10));

        var result = RoomNormalization.of(HOST, List.of(host, an, linh), NOW);

        assertThat(result.expiredMembershipIds()).containsExactly(host.membershipId());
        assertThat(result.hostUserId()).isEqualTo(LINH);
        assertThat(result.hostChanged()).isTrue();
    }

    // FR-HOST-07: with nobody connected to take over, the room awaits a Host; reserved members do not count as successors.
    @Test
    void aHostWhoseReservationRanOutLeavesTheRoomAwaitingAHostWhenNobodyIsConnected() {
        var host = disconnected(HOST, EARLY, NOW.minusSeconds(5));
        var an = disconnected(AN, EARLY.plusSeconds(10), NOW.plusSeconds(10));

        var result = RoomNormalization.of(HOST, List.of(host, an), NOW);

        assertThat(result.hostUserId()).isNull();
        assertThat(result.hostChanged()).isTrue();
    }

    @Test
    void aHostWhoWasRemovedLosesTheRoomToo() {
        var host = withStatus(HOST, MembershipStatus.REMOVED, EARLY);
        var an = connected(AN, EARLY.plusSeconds(10));

        assertThat(RoomNormalization.of(HOST, List.of(host, an), NOW).hostUserId()).isEqualTo(AN);
    }

    // Only a WebSocket attachment makes somebody Host: time passing never does (watch-party.md §5.2).
    @Test
    void aRoomAwaitingAHostStaysThatWayWhateverTheMembersDo() {
        var an = connected(AN, EARLY);

        var result = RoomNormalization.of(null, List.of(an), NOW);

        assertThat(result.hostUserId()).isNull();
        assertThat(result.hostChanged()).isFalse();
    }

}
