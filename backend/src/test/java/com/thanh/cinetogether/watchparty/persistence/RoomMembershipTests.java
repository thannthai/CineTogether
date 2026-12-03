package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.thanh.cinetogether.watchparty.domain.membership.MemberState;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;

// What a member row does by itself, without a database: it is read back through toState().
class RoomMembershipTests {

    private static final Instant JOINED = Instant.parse("2026-11-15T08:00:00Z");
    private static final Instant LATER = Instant.parse("2026-11-15T09:00:00Z");
    private static final RoomPolicy POLICY = RoomPolicy.standard();

    private static RoomMembership expiredMember(UUID id, UUID roomId, UUID userId) {
        RoomMembership member = RoomMembership.reserve(id, roomId, userId, JOINED, POLICY);
        member.expire(JOINED.plusSeconds(60));
        return member;
    }

    @Test
    void aMemberWhoRanOutComesBackWithAFreshJoinTimeAndReservation() {
        RoomMembership member = expiredMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        member.rejoin(LATER, POLICY);

        MemberState state = member.toState();
        assertThat(state.status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(state.joinedAt()).isEqualTo(LATER);
        assertThat(state.reconnectDeadlineAt()).isEqualTo(LATER.plusSeconds(30));
    }

    // Joining again reuses the row: it is the same membership of the same user in the same room, not a new one.
    @Test
    void rejoiningKeepsTheSameRowIdentity() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        RoomMembership member = expiredMember(id, UUID.randomUUID(), userId);

        member.rejoin(LATER, POLICY);

        assertThat(member.getId()).isEqualTo(id);
        assertThat(member.toState().userId()).isEqualTo(userId);
    }

}
