package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.thanh.cinetogether.watchparty.domain.membership.LeaveDecision.Kind;

/** What happens when a member leaves of their own will (watch-party.md §5.2, Voluntary Host Leave). */
public final class LeaveRules {

    private LeaveRules() {
    }

    // {@code members} are all the rows of the room, the leaver included; only the others are counted. A null host is a room
    // that awaits one.
    public static LeaveDecision decide(UUID leavingUserId, UUID hostUserId, Collection<MemberState> members, Instant now) {
        if (!leavingUserId.equals(hostUserId)) {
            return new LeaveDecision(Kind.MEMBER_LEFT, null);
        }
        List<MemberState> others = members.stream().filter(member -> !member.userId().equals(leavingUserId)).toList();

        // Case A: a connected member takes over, chosen as in every other succession.
        Map<UUID, UUID> userByMembership = others.stream()
                .collect(Collectors.toMap(MemberState::membershipId, MemberState::userId));
        List<MemberRef> refs = others.stream()
                .map(member -> new MemberRef(member.membershipId(),
                        MembershipRules.effectiveStatus(member.status(), member.reconnectDeadlineAt(), now), member.joinedAt()))
                .toList();
        var successor = HostSuccession.successor(refs);
        if (successor.isPresent()) {
            return new LeaveDecision(Kind.HOST_TRANSFERRED, userByMembership.get(successor.get().membershipId()));
        }

        // Case B: nobody is connected, but a reservation is still held. Case C: nobody holds a seat.
        boolean someoneHoldsASeat = others.stream()
                .anyMatch(member -> MembershipRules.occupiesSlot(member.status(), member.reconnectDeadlineAt(), now));
        return new LeaveDecision(someoneHoldsASeat ? Kind.AWAITING_HOST : Kind.ROOM_ENDED, null);
    }

}
