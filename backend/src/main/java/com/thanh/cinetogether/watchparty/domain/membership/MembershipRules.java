package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;

public final class MembershipRules {

    private MembershipRules() {
    }

    // The status judged against the clock: a reservation past its deadline is EXPIRED even if cleanup has not saved it yet.
    public static MembershipStatus effectiveStatus(MembershipStatus stored, Instant reconnectDeadlineAt, Instant now) {
        if (stored == MembershipStatus.DISCONNECTED && !reconnectDeadlineAt.isAfter(now)) {
            return MembershipStatus.EXPIRED;
        }
        return stored;
    }

    // Only CONNECTED and unexpired DISCONNECTED members take a slot (capacity).
    public static boolean occupiesSlot(MembershipStatus stored, Instant reconnectDeadlineAt, Instant now) {
        MembershipStatus status = effectiveStatus(stored, reconnectDeadlineAt, now);
        return status == MembershipStatus.CONNECTED || status == MembershipStatus.DISCONNECTED;
    }

}
