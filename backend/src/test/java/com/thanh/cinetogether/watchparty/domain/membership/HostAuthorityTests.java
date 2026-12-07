package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// Who may use the Host-only operations (kick, transfer, end): api.md §2.3 ("Connected Host"), requirements FR-HOST-08.
class HostAuthorityTests {

    private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");
    private static final Instant JOINED = Instant.parse("2026-11-15T08:00:00Z");

    private static final UUID HOST = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-4000-8000-0000000000b1");

    private static MemberState connected(UUID userId) {
        return new MemberState(UUID.randomUUID(), userId, MembershipStatus.CONNECTED, JOINED, null);
    }

    private static MemberState reserved(UUID userId, Instant deadline) {
        return new MemberState(UUID.randomUUID(), userId, MembershipStatus.DISCONNECTED, JOINED, deadline);
    }

    private static MemberState withStatus(UUID userId, MembershipStatus status) {
        return new MemberState(UUID.randomUUID(), userId, status, JOINED, null);
    }

    @Test
    void aConnectedHostIsAllowed() {
        var members = List.of(connected(HOST), connected(OTHER));

        assertThat(HostAuthority.check(HOST, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.ALLOWED);
    }

    // A Host who lost the connection and holds a reservation is still the Host, but cannot act until connected again.
    @Test
    void aHostWhoIsOnlyReservedIsHostOnly() {
        var members = List.of(reserved(HOST, NOW.plusSeconds(20)), connected(OTHER));

        assertThat(HostAuthority.check(HOST, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.HOST_ONLY);
    }

    @Test
    void aConnectedMemberWhoIsNotTheHostIsHostOnly() {
        var members = List.of(connected(HOST), connected(OTHER));

        assertThat(HostAuthority.check(OTHER, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.HOST_ONLY);
    }

    // In a room that awaits a Host nobody holds Host controls, however long they have been there.
    @Test
    void nobodyIsTheHostWhileTheRoomAwaitsOne() {
        var members = List.of(connected(OTHER));

        assertThat(HostAuthority.check(OTHER, null, members, NOW)).isEqualTo(HostAuthority.Verdict.HOST_ONLY);
    }

    @Test
    void aStrangerNeedsToBeAMember() {
        var members = List.of(connected(HOST));

        assertThat(HostAuthority.check(OTHER, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.MEMBERSHIP_REQUIRED);
    }

    // Left, removed or ran out: no seat, so not even a member; the Host's own stale row does not make them the Host.
    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"LEFT", "REMOVED", "EXPIRED"})
    void aMemberWithoutASeatNeedsToBeAMember(MembershipStatus status) {
        var members = List.of(withStatus(HOST, status), connected(OTHER));

        assertThat(HostAuthority.check(HOST, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.MEMBERSHIP_REQUIRED);
    }

    @Test
    void aReservationThatRanOutIsNoMember() {
        var members = List.of(reserved(HOST, NOW), connected(OTHER));

        assertThat(HostAuthority.check(HOST, HOST, members, NOW)).isEqualTo(HostAuthority.Verdict.MEMBERSHIP_REQUIRED);
    }

}
