package com.thanh.cinetogether.watchparty.domain.membership;

import java.time.Instant;
import java.util.UUID;

// What the Host succession needs to know about a member.
public record MemberRef(UUID membershipId, MembershipStatus status, Instant joinedAt) {
}
