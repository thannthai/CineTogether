package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;
import com.thanh.cinetogether.watchparty.domain.room.RoomStatus;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

/** The authoritative state of a room at one moment (docs/design/api.md §2.3 C), as the caller, a member, may see it. */
public record RoomSnapshot(Room room, List<Member> members, Me me, Playback playback, Instant serverTime) {

    public record Room(UUID id, RoomStatus status, Visibility visibility, UUID hostUserId, String inviteCode,
                       Instant expiresAt, int capacity, int occupiedSlots, int connectedCount) {
    }

    public record Member(UUID membershipId, UUID userId, String displayName, MembershipStatus status, Instant joinedAt) {
    }

    public record Me(UUID membershipId, MembershipStatus status, Instant reconnectDeadlineAt) {
    }

    public record Playback(MovieSelection selection, PlaybackStatus status, long positionMs, Instant referenceAt,
                           long version) {
    }

}
