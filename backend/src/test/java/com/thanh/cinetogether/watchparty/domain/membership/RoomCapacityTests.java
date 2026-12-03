package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

// Rules: docs/design/watch-party.md §2.3 and §4.1, requirements FR-ROOM-03 and FR-CONN-08.
class RoomCapacityTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");
    private static final int CAPACITY = 6;

    private static MemberState member(MembershipStatus status, Instant deadline) {
        return new MemberState(UUID.randomUUID(), UUID.randomUUID(), status, NOW.minusSeconds(600), deadline);
    }

    private static List<MemberState> connected(int count) {
        List<MemberState> members = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            members.add(member(MembershipStatus.CONNECTED, null));
        }
        return members;
    }

    @Test
    void connectedMembersAndReservationsStillHeldTakeASlotAndTheOthersDoNot() {
        List<MemberState> members = List.of(
                member(MembershipStatus.CONNECTED, null),
                member(MembershipStatus.CONNECTED, null),
                member(MembershipStatus.DISCONNECTED, NOW.plusSeconds(10)),
                member(MembershipStatus.DISCONNECTED, NOW.minusSeconds(1)),
                member(MembershipStatus.LEFT, null),
                member(MembershipStatus.REMOVED, null),
                member(MembershipStatus.EXPIRED, null));

        assertThat(RoomCapacity.occupiedSlots(members, NOW)).isEqualTo(3);
    }

    @Test
    void aRoomWithNobodyInItHasAFreeSlot() {
        assertThat(RoomCapacity.hasFreeSlot(List.of(), CAPACITY, NOW)).isTrue();
    }

    @Test
    void aRoomWithOneSlotLeftHasAFreeSlot() {
        assertThat(RoomCapacity.hasFreeSlot(connected(5), CAPACITY, NOW)).isTrue();
    }

    @Test
    void aFullRoomHasNoFreeSlot() {
        assertThat(RoomCapacity.hasFreeSlot(connected(6), CAPACITY, NOW)).isFalse();
    }

    // FR-CONN-08: a reservation still within its deadline holds its slot, even though nobody is connected in it yet.
    @Test
    void aReservationWithinItsDeadlineStillFillsTheRoom() {
        List<MemberState> members = new ArrayList<>(connected(5));
        members.add(member(MembershipStatus.DISCONNECTED, NOW.plusSeconds(1)));

        assertThat(RoomCapacity.hasFreeSlot(members, CAPACITY, NOW)).isFalse();
    }

    // An expired reservation frees its slot at once, before any cleanup has saved it.
    @Test
    void anExpiredReservationDoesNotFillTheRoom() {
        List<MemberState> members = new ArrayList<>(connected(5));
        members.add(member(MembershipStatus.DISCONNECTED, NOW.minusSeconds(1)));

        assertThat(RoomCapacity.hasFreeSlot(members, CAPACITY, NOW)).isTrue();
    }

}
