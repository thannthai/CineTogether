package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;

/** What a user gets back from joining: their membership, in the state it is in now. */
public record JoinedRoom(UUID roomId, UUID membershipId, MembershipStatus status, Instant reconnectDeadlineAt) {
}
