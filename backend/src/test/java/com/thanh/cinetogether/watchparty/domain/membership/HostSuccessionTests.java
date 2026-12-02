package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// Rules: docs/design/watch-party.md §5.2 and §5.3, requirements BR-HOST-03.
class HostSuccessionTests {

    private static final Instant T0 = Instant.parse("2026-11-15T08:00:00Z");

    private static MemberRef member(String id, MembershipStatus status, Instant joinedAt) {
        return new MemberRef(UUID.fromString(id), status, joinedAt);
    }

    private static MemberRef connected(String id, Instant joinedAt) {
        return member(id, MembershipStatus.CONNECTED, joinedAt);
    }

    @Test
    void nobodyToChooseWhenThereAreNoMembers() {
        assertThat(HostSuccession.successor(List.of())).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"DISCONNECTED", "LEFT", "REMOVED", "EXPIRED"})
    void aMemberWhoIsNotConnectedIsNeverChosen(MembershipStatus status) {
        var members = List.of(member("00000000-0000-4000-8000-000000000001", status, T0));

        assertThat(HostSuccession.successor(members)).isEmpty();
    }

    @Test
    void theConnectedMemberWhoJoinedEarliestIsChosen() {
        var late = connected("00000000-0000-4000-8000-000000000001", T0.plusSeconds(60));
        var early = connected("00000000-0000-4000-8000-000000000002", T0);
        var middle = connected("00000000-0000-4000-8000-000000000003", T0.plusSeconds(30));

        assertThat(HostSuccession.successor(List.of(late, early, middle))).contains(early);
    }

    // The member who joined first but lost the connection must not become Host.
    @Test
    void anEarlierMemberWhoIsDisconnectedIsSkipped() {
        var gone = member("00000000-0000-4000-8000-000000000001", MembershipStatus.DISCONNECTED, T0);
        var here = connected("00000000-0000-4000-8000-000000000002", T0.plusSeconds(60));

        assertThat(HostSuccession.successor(List.of(gone, here))).contains(here);
    }

    @Test
    void onEqualJoinTimesTheSmallerMembershipIdWins() {
        var larger = connected("00000000-0000-4000-8000-000000000009", T0);
        var smaller = connected("00000000-0000-4000-8000-000000000002", T0);

        assertThat(HostSuccession.successor(List.of(larger, smaller))).contains(smaller);
    }

    // PostgreSQL orders a uuid byte by byte, so 7fff... is smaller than 8000...; UUID.compareTo in Java says the opposite.
    @Test
    void idsAreOrderedLikeTheDatabaseDoesNotLikeJavaUuidCompareTo() {
        var startsWith7f = connected("7fffffff-ffff-4fff-8fff-ffffffffffff", T0);
        var startsWith80 = connected("80000000-0000-4000-8000-000000000000", T0);

        assertThat(HostSuccession.successor(List.of(startsWith80, startsWith7f))).contains(startsWith7f);
    }

}
