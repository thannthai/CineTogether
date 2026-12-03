package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.UUID;

// A member as stored: what is needed to judge, at a given moment, who has lost their reserved slot.
public record MemberState(UUID membershipId, UUID userId, MembershipStatus status, Instant joinedAt,
                          Instant reconnectDeadlineAt) {
}
