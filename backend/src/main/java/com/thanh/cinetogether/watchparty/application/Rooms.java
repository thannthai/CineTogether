package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;
import com.thanh.cinetogether.watchparty.persistence.RoomMembership;
import com.thanh.cinetogether.watchparty.persistence.RoomMemberships;
import com.thanh.cinetogether.watchparty.persistence.RoomPlaybackState;
import com.thanh.cinetogether.watchparty.persistence.RoomPlaybackStates;
import com.thanh.cinetogether.watchparty.persistence.WatchRoom;
import com.thanh.cinetogether.watchparty.persistence.WatchRooms;

@Service
public class Rooms {

    private final WatchRooms watchRooms;
    private final RoomMemberships memberships;
    private final RoomPlaybackStates playbackStates;
    private final MovieSelectionCheck selectionCheck;
    private final RoomPolicy policy;
    private final InviteCodes inviteCodes;
    private final Clock clock;
    private final TransactionTemplate transaction;

    Rooms(WatchRooms watchRooms, RoomMemberships memberships, RoomPlaybackStates playbackStates,
          MovieSelectionCheck selectionCheck, RoomPolicy policy, InviteCodes inviteCodes, Clock clock,
          PlatformTransactionManager transactionManager) {
        this.watchRooms = watchRooms;
        this.memberships = memberships;
        this.playbackStates = playbackStates;
        this.selectionCheck = selectionCheck;
        this.policy = policy;
        this.inviteCodes = inviteCodes;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // Creates the room, the creator's reserved seat and the first playback state, or nothing at all.
    public CreatedRoom create(UUID hostUserId, Visibility visibility, MovieSelection selection) {
        // The provider is asked before any transaction opens, so a slow provider never holds a database connection.
        if (selection != null) {
            MovieSelectionCheck.Result result = selectionCheck.check(selection.providerKey(), selection.movieId(),
                    selection.episodeId());
            if (result != MovieSelectionCheck.Result.VALID) {
                throw new InvalidSelectionException(result == MovieSelectionCheck.Result.MOVIE_NOT_FOUND
                        ? "The chosen movie does not exist." : "The chosen episode does not exist.");
            }
        }

        Instant now = Instant.now(clock);
        UUID roomId = UUID.randomUUID();
        String inviteCode = inviteCodes.next();
        WatchRoom room = WatchRoom.create(roomId, inviteCode, visibility, hostUserId, now, policy);

        // One transaction for the three rows: if any save fails, none of them stays. A new room has no row to lock yet.
        transaction.executeWithoutResult(status -> {
            watchRooms.save(room);
            memberships.save(RoomMembership.reserve(UUID.randomUUID(), roomId, hostUserId, now, policy));
            playbackStates.save(RoomPlaybackState.initial(roomId, now, selection));
        });
        return new CreatedRoom(roomId, visibility, inviteCode, policy.expiresAt(now));
    }

}
