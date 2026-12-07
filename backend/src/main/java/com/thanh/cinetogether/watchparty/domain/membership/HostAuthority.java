package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/** Who may use the Host-only operations (kick, transfer, end): the Host, while connected (api.md §2.3, FR-HOST-08). */
public final class HostAuthority {

    public enum Verdict {
        ALLOWED,
        /** The caller holds no seat in the room, so they are not even a member. */
        MEMBERSHIP_REQUIRED,
        /** A member, but not the Host, or the Host while only reserved (not connected). */
        HOST_ONLY
    }

    private HostAuthority() {
    }

    // {@code hostUserId} is null while the room awaits a Host: then nobody is allowed.
    public static Verdict check(UUID userId, UUID hostUserId, Collection<MemberState> members, Instant now) {
        MemberState caller = members.stream()
                .filter(member -> member.userId().equals(userId))
                .filter(member -> MembershipRules.occupiesSlot(member.status(), member.reconnectDeadlineAt(), now))
                .findFirst()
                .orElse(null);
        if (caller == null) {
            return Verdict.MEMBERSHIP_REQUIRED;
        }
        if (!userId.equals(hostUserId) || caller.status() != MembershipStatus.CONNECTED) {
            return Verdict.HOST_ONLY;
        }
        return Verdict.ALLOWED;
    }

}
