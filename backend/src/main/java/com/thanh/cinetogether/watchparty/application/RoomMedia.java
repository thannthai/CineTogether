package com.thanh.cinetogether.watchparty.application;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.thanh.cinetogether.identity.DisplayNameLookup;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.MediaUnavailableException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.persistence.RoomMemberships;

/**
 * Camera and microphone of a room (FR-MEDIA-01 to FR-MEDIA-04). Only the right to join the call is decided here: a member who is connected
 * to an active room gets a token; the media itself never passes through this application.
 */
@Service
public class RoomMedia {

    private final RoomOperations operations;
    private final RoomMemberships memberships;
    private final DisplayNameLookup displayNames;
    private final MediaProvider media;

    RoomMedia(RoomOperations operations, RoomMemberships memberships, DisplayNameLookup displayNames, MediaProvider media) {
        this.operations = operations;
        this.memberships = memberships;
        this.displayNames = displayNames;
        this.media = media;
    }

    // Same frame as the snapshot: the room is locked, checked against its deadlines and up to date first, so a room that is over or a seat that
    // ran out gives no token. The token is made after the commit, so the lock is not held for the name lookup.
    public MediaAccess join(UUID userId, UUID roomId) {
        if (!media.configured()) {
            throw new MediaUnavailableException();
        }
        RoomOutcome<UUID> outcome = operations.run(roomId, (room, now) -> {
            memberships.findByRoomIdAndUserId(room.getId(), userId)
                    // Connected, not merely holding a seat: a person who only joined over REST (or lost their connection) is not yet in the room,
                    // and a reservation that runs out later would leave them in the call with no seat.
                    .filter(member -> member.getStatus() == MembershipStatus.CONNECTED)
                    .orElseThrow(MembershipRequiredException::new);
            return room.getId();
        });
        return switch (outcome) {
            case RoomOutcome.Done<UUID> done -> media.accessFor(done.value(), userId, displayNames.displayNames(List.of(userId)).get(userId));
            case RoomOutcome.Ended<UUID> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<UUID> gone -> throw new RoomNotFoundException();
        };
    }

}
