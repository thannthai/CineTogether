package com.thanh.cinetogether.watchparty.domain.membership;

// Stored value of a membership; see docs/design/watch-party.md §2.3.
public enum MembershipStatus {
    CONNECTED,
    DISCONNECTED,
    LEFT,
    REMOVED,
    EXPIRED
}
