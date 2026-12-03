package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What time has changed in a room since it was last saved (watch-party.md §7.4, step 2): the reservations that ran out,
 * and the Host after that. {@code hostUserId} is the Host once the changes are applied, null when the room awaits one.
 */
public record RoomNormalization(Set<UUID> expiredMembershipIds, UUID hostUserId, boolean hostChanged) {

    public static RoomNormalization of(UUID hostUserId, Collection<MemberState> members, Instant now) {
        // Only a DISCONNECTED member can run out: the others are not waiting for a reservation to end.
        Set<UUID> expired = new LinkedHashSet<>();
        for (MemberState member : members) {
            if (member.status() == MembershipStatus.DISCONNECTED && effectiveStatus(member, now) == MembershipStatus.EXPIRED) {
                expired.add(member.membershipId());
            }
        }

        // A room awaiting a Host stays that way: only a WebSocket attachment makes somebody Host, never time.
        if (hostUserId == null || isEligible(hostUserId, members, now)) {
            return new RoomNormalization(expired, hostUserId, false);
        }

        Map<UUID, UUID> userByMembership = members.stream()
                .collect(Collectors.toMap(MemberState::membershipId, MemberState::userId));
        List<MemberRef> others = members.stream()
                .filter(member -> !member.userId().equals(hostUserId))
                .map(member -> new MemberRef(member.membershipId(), effectiveStatus(member, now), member.joinedAt()))
                .toList();
        UUID successor = HostSuccession.successor(others).map(ref -> userByMembership.get(ref.membershipId())).orElse(null);
        return new RoomNormalization(expired, successor, !Objects.equals(hostUserId, successor));
    }

    // The Host keeps the room while connected, or reserved and not yet past the deadline (watch-party.md §2.3).
    private static boolean isEligible(UUID hostUserId, Collection<MemberState> members, Instant now) {
        return members.stream()
                .filter(member -> member.userId().equals(hostUserId))
                .map(member -> effectiveStatus(member, now))
                .anyMatch(status -> status == MembershipStatus.CONNECTED || status == MembershipStatus.DISCONNECTED);
    }

    private static MembershipStatus effectiveStatus(MemberState member, Instant now) {
        return MembershipRules.effectiveStatus(member.status(), member.reconnectDeadlineAt(), now);
    }

}
