package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// Rules: docs/design/watch-party.md §5.2 (Voluntary Host Leave, cases A, B and C) and requirements FR-ROOM-08, FR-ROOM-09.
class LeaveRulesTests {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");
    private static final Instant JOINED = Instant.parse("2026-11-15T08:00:00Z");

    private static final UUID HOST = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER_USER = UUID.fromString("00000000-0000-4000-8000-0000000000b1");

    // The id of the membership is derived from the user so a test can tell who is who.
    private static MemberState connected(UUID userId, Instant joinedAt) {
        return new MemberState(membershipOf(userId), userId, MembershipStatus.CONNECTED, joinedAt, null);
    }

    private static MemberState reserved(UUID userId, Instant deadline) {
        return new MemberState(membershipOf(userId), userId, MembershipStatus.DISCONNECTED, JOINED, deadline);
    }

    private static MemberState withStatus(UUID userId, MembershipStatus status) {
        return new MemberState(membershipOf(userId), userId, status, JOINED, null);
    }

    private static UUID membershipOf(UUID userId) {
        return new UUID(userId.getMostSignificantBits(), userId.getLeastSignificantBits() + 1);
    }

    private static UUID user(String id) {
        return UUID.fromString(id);
    }

    // A regular member, a former Host, or any member of a room that awaits a Host: just an ordinary member leaving.
    @Test
    void aMemberWhoIsNotTheHostSimplyLeaves() {
        var members = List.of(connected(HOST, JOINED), connected(OTHER_USER, JOINED));

        LeaveDecision decision = LeaveRules.decide(OTHER_USER, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.MEMBER_LEFT);
        assertThat(decision.newHostUserId()).isNull();
    }

    @Test
    void anyoneLeavingARoomThatAwaitsAHostSimplyLeaves() {
        var members = List.of(connected(OTHER_USER, JOINED));

        LeaveDecision decision = LeaveRules.decide(OTHER_USER, null, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.MEMBER_LEFT);
    }

    // Case A: somebody else is connected, so they take over.
    @Test
    void theHostLeavingHandsTheRoomToAConnectedMember() {
        var members = List.of(connected(HOST, JOINED), connected(OTHER_USER, JOINED.plusSeconds(60)));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.HOST_TRANSFERRED);
        assertThat(decision.newHostUserId()).isEqualTo(OTHER_USER);
    }

    @Test
    void theConnectedMemberWhoJoinedEarliestTakesOver() {
        UUID early = user("00000000-0000-4000-8000-0000000000c1");
        UUID late = user("00000000-0000-4000-8000-0000000000c2");
        var members = List.of(connected(HOST, JOINED), connected(late, JOINED.plusSeconds(120)),
                connected(early, JOINED.plusSeconds(30)));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.newHostUserId()).isEqualTo(early);
    }

    // A reserved (DISCONNECTED) member is not a successor, even one who joined before the connected ones.
    @Test
    void aReservedMemberIsNotChosenWhileAConnectedOneExists() {
        UUID reservedUser = user("00000000-0000-4000-8000-0000000000d1");
        var members = List.of(connected(HOST, JOINED), reserved(reservedUser, NOW.plusSeconds(20)),
                connected(OTHER_USER, JOINED.plusSeconds(600)));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.HOST_TRANSFERRED);
        assertThat(decision.newHostUserId()).isEqualTo(OTHER_USER);
    }

    // Equal join times: the smaller membership id wins, compared as PostgreSQL compares a uuid (by bytes), as in HostSuccession.
    @Test
    void onEqualJoinTimesTheSmallerMembershipIdTakesOver() {
        UUID small = user("00000000-0000-4000-8000-0000000000e1");
        UUID big = user("80000000-0000-4000-8000-0000000000e1");
        var members = List.of(connected(HOST, JOINED), connected(big, JOINED), connected(small, JOINED));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.newHostUserId()).isEqualTo(small);
    }

    // Case B: nobody is connected but a reservation is still held, so the room waits for a Host.
    @Test
    void theHostLeavingLeavesTheRoomAwaitingAHostWhenOnlyReservationsRemain() {
        var members = List.of(connected(HOST, JOINED), reserved(OTHER_USER, NOW.plusSeconds(20)));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.AWAITING_HOST);
        assertThat(decision.newHostUserId()).isNull();
    }

    // Case C: nobody is left, and a reservation that ran out (even exactly now) is nobody.
    @Test
    void theHostLeavingEndsTheRoomWhenNobodyIsLeft() {
        var members = List.of(connected(HOST, JOINED));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.ROOM_ENDED);
        assertThat(decision.newHostUserId()).isNull();
    }

    @Test
    void aReservationThatRanOutDoesNotKeepTheRoomAlive() {
        var members = List.of(connected(HOST, JOINED), reserved(OTHER_USER, NOW));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.ROOM_ENDED);
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"LEFT", "REMOVED", "EXPIRED"})
    void membersWithoutASeatDoNotKeepTheRoomAlive(MembershipStatus status) {
        var members = List.of(connected(HOST, JOINED), withStatus(OTHER_USER, status));

        LeaveDecision decision = LeaveRules.decide(HOST, HOST, members, NOW);

        assertThat(decision.kind()).isEqualTo(LeaveDecision.Kind.ROOM_ENDED);
    }

}
