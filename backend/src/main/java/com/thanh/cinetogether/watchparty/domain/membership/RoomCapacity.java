package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.Collection;

/** How full a room is (requirements FR-ROOM-03, FR-CONN-08): connected members and reservations still held take a slot. */
public final class RoomCapacity {

    private RoomCapacity() {
    }

    public static int occupiedSlots(Collection<MemberState> members, Instant now) {
        return (int) members.stream()
                .filter(member -> MembershipRules.occupiesSlot(member.status(), member.reconnectDeadlineAt(), now))
                .count();
    }

    public static boolean hasFreeSlot(Collection<MemberState> members, int capacity, Instant now) {
        return occupiedSlots(members, now) < capacity;
    }

}
