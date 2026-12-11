package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.identity.DisplayNameLookup;
import com.thanh.cinetogether.watchparty.domain.membership.HostAuthority;
import com.thanh.cinetogether.watchparty.domain.membership.LeaveDecision;
import com.thanh.cinetogether.watchparty.domain.membership.LeaveRules;
import com.thanh.cinetogether.watchparty.domain.membership.MemberState;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipRules;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.membership.RoomCapacity;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackRules;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidInviteException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidTargetException;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.SelectionCheckUnavailableException;
import com.thanh.cinetogether.watchparty.domain.room.SessionReplacedException;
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
    private final RoomOperations operations;
    private final MovieSelectionCheck selectionCheck;
    private final DisplayNameLookup displayNames;
    private final RoomPolicy policy;
    private final InviteCodes inviteCodes;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;

    Rooms(WatchRooms watchRooms, RoomMemberships memberships, RoomPlaybackStates playbackStates,
          RoomOperations operations, MovieSelectionCheck selectionCheck, DisplayNameLookup displayNames, RoomPolicy policy, InviteCodes inviteCodes, Clock clock,
          ApplicationEventPublisher events, PlatformTransactionManager transactionManager) {
        this.watchRooms = watchRooms;
        this.memberships = memberships;
        this.playbackStates = playbackStates;
        this.operations = operations;
        this.selectionCheck = selectionCheck;
        this.displayNames = displayNames;
        this.policy = policy;
        this.inviteCodes = inviteCodes;
        this.clock = clock;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // The state of the room for a member who holds a seat in it. It runs in the frame like every operation on a room, so
    // the room is locked and brought up to date with the clock first; nothing is changed by the action itself.
    public RoomSnapshot snapshot(UUID userId, UUID roomId) {
        RoomOutcome<RoomSnapshot> outcome = operations.run(roomId, (room, now) -> snapshotLocked(room, userId, now));
        return switch (outcome) {
            case RoomOutcome.Done<RoomSnapshot> done -> done.value();
            case RoomOutcome.Ended<RoomSnapshot> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<RoomSnapshot> notFound -> throw new RoomNotFoundException();
        };
    }

    // Runs inside the frame's transaction, with the room locked and up to date.
    private RoomSnapshot snapshotLocked(WatchRoom room, UUID userId, Instant now) {
        List<MemberState> seats = memberships.findByRoomId(room.getId()).stream().map(RoomMembership::toState)
                .filter(member -> MembershipRules.occupiesSlot(member.status(), member.reconnectDeadlineAt(), now))
                .toList();
        MemberState mine = seats.stream().filter(member -> member.userId().equals(userId)).findFirst()
                .orElseThrow(MembershipRequiredException::new);

        Map<UUID, String> names = displayNames.displayNames(seats.stream().map(MemberState::userId).toList());
        List<RoomSnapshot.Member> members = seats.stream()
                .map(member -> new RoomSnapshot.Member(member.membershipId(), member.userId(),
                        names.get(member.userId()), member.status(), member.joinedAt()))
                .toList();
        int connected = (int) seats.stream().filter(member -> member.status() == MembershipStatus.CONNECTED).count();

        RoomPlaybackState state = playbackStates.findById(room.getId()).orElseThrow();
        return new RoomSnapshot(
                new RoomSnapshot.Room(room.getId(), room.getStatus(), room.getVisibility(), room.getHostUserId(),
                        room.getInviteCode(), room.getExpiresAt(), policy.capacity(), seats.size(), connected),
                members,
                new RoomSnapshot.Me(mine.membershipId(), mine.status(), mine.reconnectDeadlineAt()),
                new RoomSnapshot.Playback(state.selection(), state.getStatus(), state.getPositionMs(),
                        state.getReferenceAt(), state.getVersion()),
                now);
    }

    // The Host ends the room for everyone. Only the connected Host may (the check runs first, under the room lock).
    public void end(UUID userId, UUID roomId) {
        RoomOutcome<Void> outcome = operations.run(roomId, (room, now) -> {
            requireConnectedHost(room, userId, now);
            room.end(EndReason.HOST_ENDED, now);
            return null;
        });
        switch (outcome) {
            case RoomOutcome.Done<Void> done -> events.publishEvent(new RoomEvent.RoomEnded(roomId, EndReason.HOST_ENDED));
            case RoomOutcome.Ended<Void> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<Void> notFound -> throw new RoomNotFoundException();
        }
    }

    // The gate of every Host-only operation, run inside the frame's transaction: the room is locked and up to date, so the
    // Host recorded on it and the members are what they are now, and nothing can change them before the operation is done.
    // It returns the members it read, so the operation does not read them again.
    private List<MemberState> requireConnectedHost(WatchRoom room, UUID userId, Instant now) {
        List<MemberState> members = memberships.findByRoomId(room.getId()).stream().map(RoomMembership::toState).toList();
        switch (HostAuthority.check(userId, room.getHostUserId(), members, now)) {
            case ALLOWED -> { }
            case MEMBERSHIP_REQUIRED -> throw new MembershipRequiredException();
            case HOST_ONLY -> throw new HostOnlyException();
        }
        return members;
    }

    // The Host hands the room to another member who is connected now (FR-ROOM-06). The target id comes from the client, so it is
    // looked for among the members of this very room: an id of another room, or an unknown one, is just not found.
    public TransferResult transferHost(UUID userId, UUID roomId, UUID targetMembershipId) {
        RoomOutcome<TransferResult> outcome = operations.run(roomId, (room, now) -> {
            List<MemberState> members = requireConnectedHost(room, userId, now);
            MemberState target = members.stream()
                    .filter(member -> member.membershipId().equals(targetMembershipId))
                    .findFirst()
                    .orElseThrow(InvalidTargetException::new);
            if (target.userId().equals(userId) || target.status() != MembershipStatus.CONNECTED) {
                throw new InvalidTargetException();
            }
            room.changeHost(target.userId());
            return new TransferResult(target.userId());
        });
        return switch (outcome) {
            case RoomOutcome.Done<TransferResult> done -> {
                events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.HOST_CHANGED));
                yield done.value();
            }
            case RoomOutcome.Ended<TransferResult> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<TransferResult> notFound -> throw new RoomNotFoundException();
        };
    }

    // The Host removes a member who holds a seat (connected, or reserved and not past the deadline). The target id comes from the
    // client, so it is looked for among the members of this room only; the Host cannot remove themself.
    public void kick(UUID userId, UUID roomId, UUID targetMembershipId) {
        RoomOutcome<UUID> outcome = operations.run(roomId, (room, now) -> {
            List<MemberState> members = requireConnectedHost(room, userId, now);
            MemberState target = members.stream()
                    .filter(member -> member.membershipId().equals(targetMembershipId))
                    .findFirst()
                    .orElseThrow(InvalidTargetException::new);
            boolean holdsASeat = MembershipRules.occupiesSlot(target.status(), target.reconnectDeadlineAt(), now);
            if (target.userId().equals(userId) || !holdsASeat) {
                throw new InvalidTargetException();
            }
            memberships.findById(targetMembershipId).orElseThrow().remove(now);
            return target.userId();
        });
        switch (outcome) {
            // The removed user's connection is closed, and the others read the snapshot again.
            case RoomOutcome.Done<UUID> done -> {
                events.publishEvent(new RoomEvent.MemberRemoved(roomId, done.value(), RoomEvent.Departure.KICKED));
                events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_REMOVED));
            }
            case RoomOutcome.Ended<UUID> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<UUID> notFound -> throw new RoomNotFoundException();
        }
    }

    // A member gives up their seat. When the Host leaves, the room is handed over, left awaiting a Host, or ended
    // (watch-party.md §5.2, cases A, B and C), all in the one transaction the frame holds.
    public LeaveResult leave(UUID userId, UUID roomId) {
        RoomOutcome<LeaveWork> outcome = operations.run(roomId, (room, now) -> leaveLocked(room, userId, now));
        return switch (outcome) {
            case RoomOutcome.Done<LeaveWork> done -> {
                publishLeave(roomId, userId, done.value().kind());
                if (done.value().paused() != null) {
                    events.publishEvent(new RoomEvent.PlaybackUpdated(roomId, done.value().paused()));
                }
                yield done.value().result();
            }
            case RoomOutcome.Ended<LeaveWork> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<LeaveWork> notFound -> throw new RoomNotFoundException();
        };
    }

    // What came out of a leave inside the transaction: the answer for the leaver, and what the room decided (to tell the others).
    private record LeaveWork(LeaveResult result, LeaveDecision.Kind kind, PlaybackState paused) {
    }

    // The leaver's connection is closed; a room that ended is over for everyone; otherwise the others read the snapshot again.
    private void publishLeave(UUID roomId, UUID userId, LeaveDecision.Kind kind) {
        events.publishEvent(new RoomEvent.MemberRemoved(roomId, userId, RoomEvent.Departure.LEFT));
        if (kind == LeaveDecision.Kind.ROOM_ENDED) {
            events.publishEvent(new RoomEvent.RoomEnded(roomId, EndReason.LAST_MEMBER_LEFT));
            return;
        }
        events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_LEFT));
        if (kind == LeaveDecision.Kind.HOST_TRANSFERRED || kind == LeaveDecision.Kind.AWAITING_HOST) {
            events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.HOST_CHANGED));
        }
    }

    // Runs inside the frame's transaction, with the room locked and up to date.
    private LeaveWork leaveLocked(WatchRoom room, UUID userId, Instant now) {
        RoomMembership leaver = memberships.findByRoomIdAndUserId(room.getId(), userId)
                .filter(member -> holdsASeat(member, now))
                .orElseThrow(MembershipRequiredException::new);

        // The decision is taken on the rows as they are before the leaver is changed.
        List<MemberState> members = memberships.findByRoomId(room.getId()).stream().map(RoomMembership::toState).toList();
        LeaveDecision decision = LeaveRules.decide(userId, room.getHostUserId(), members, now);

        leaver.leave(now);
        switch (decision.kind()) {
            case MEMBER_LEFT -> {
            }
            case HOST_TRANSFERRED -> room.changeHost(decision.newHostUserId());
            case AWAITING_HOST -> room.changeHost(null);
            case ROOM_ENDED -> room.end(EndReason.LAST_MEMBER_LEFT, now);
        }
        LeaveResult result = new LeaveResult(switch (decision.kind()) {
            case MEMBER_LEFT, AWAITING_HOST -> LeaveResult.Outcome.LEFT;
            case HOST_TRANSFERRED -> LeaveResult.Outcome.HOST_TRANSFERRED;
            case ROOM_ENDED -> LeaveResult.Outcome.ROOM_ENDED;
        }, decision.newHostUserId());
        // A Host who leaves with nobody connected to take over leaves nobody at the remote: the playback stops. When somebody takes over,
        // it goes on.
        PlaybackState paused = decision.kind() == LeaveDecision.Kind.AWAITING_HOST ? pausePlayback(room, now) : null;
        return new LeaveWork(result, decision.kind(), paused);
    }

    // Joins a room by its invitation code: the user gets a seat reserved for the length of the reconnect deadline.
    public JoinedRoom join(UUID userId, String inviteCode) {
        // The code is not the key of the room, so the room is found first, without a lock; RoomOperations then locks it by id.
        WatchRoom found = watchRooms.findByInviteCode(inviteCode).orElseThrow(InvalidInviteException::new);
        return joinFound(found.getId(), userId, InvalidInviteException::new);
    }

    // Joins a PUBLIC room by its id (FR-PUB-06), with the same rules. A PRIVATE room is answered exactly like a room that does not
    // exist, so nobody can find out by trying ids whether a private room has one.
    public JoinedRoom joinPublic(UUID userId, UUID roomId) {
        WatchRoom found = watchRooms.findById(roomId)
                .filter(room -> room.getVisibility() == Visibility.PUBLIC)
                .orElseThrow(RoomNotFoundException::new);
        return joinFound(found.getId(), userId, RoomNotFoundException::new);
    }

    // The part both ways in share. {@code notFound} says what to throw if the room is gone by the time it is locked.
    private JoinedRoom joinFound(UUID roomId, UUID userId, Supplier<RuntimeException> notFound) {
        // The lambda is the action: the work of Join, run by the frame once the room is locked, checked and normalized.
        RoomOutcome<JoinWork> outcome = operations.run(roomId, (room, now) -> joinLocked(room, userId, now));

        // The frame has finished its transaction here, so these exceptions cannot undo what it saved (such as an ENDED).
        return switch (outcome) {
            case RoomOutcome.Done<JoinWork> done -> {
                // Only a seat that is new (or taken again) changes who is in the room; a repeated Join changes nothing.
                if (done.value().newSeat()) {
                    events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_JOINED));
                }
                yield done.value().joined();
            }
            case RoomOutcome.Ended<JoinWork> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<JoinWork> gone -> throw notFound.get();
        };
    }

    // What came out of a Join inside the transaction: the answer, and whether the room has a member it did not have before.
    private record JoinWork(JoinedRoom joined, boolean newSeat) {
    }

    // Runs inside the frame's transaction, with the room locked and up to date.
    private JoinWork joinLocked(WatchRoom room, UUID userId, Instant now) {
        Optional<RoomMembership> existing = memberships.findByRoomIdAndUserId(room.getId(), userId);

        // Already seated (connected, or reserved and not past the deadline): answer with what it is, and do not extend it.
        if (existing.isPresent() && holdsASeat(existing.get(), now)) {
            return new JoinWork(joinedRoom(room, existing.get()), false);
        }

        List<MemberState> members = memberships.findByRoomId(room.getId()).stream().map(RoomMembership::toState).toList();
        if (!RoomCapacity.hasFreeSlot(members, policy.capacity(), now)) {
            throw new RoomFullException();
        }

        if (existing.isPresent()) {
            // Left, removed or ran out: the same row comes back with a fresh reservation.
            existing.get().rejoin(now, policy);
            return new JoinWork(joinedRoom(room, existing.get()), true);
        }
        RoomMembership reserved = memberships.save(RoomMembership.reserve(UUID.randomUUID(), room.getId(), userId, now, policy));
        return new JoinWork(joinedRoom(room, reserved), true);
    }

    private static boolean holdsASeat(RoomMembership member, Instant now) {
        MemberState state = member.toState();
        return MembershipRules.occupiesSlot(state.status(), state.reconnectDeadlineAt(), now);
    }

    private static JoinedRoom joinedRoom(WatchRoom room, RoomMembership member) {
        MemberState state = member.toState();
        return new JoinedRoom(room.getId(), state.membershipId(), state.status(), state.reconnectDeadlineAt());
    }

    // Asks the provider whether the movie (and episode) exist. A provider failure is thrown as it is: it is not an answer.
    private void validateSelection(MovieSelection selection) {
        MovieSelectionCheck.Result result = selectionCheck.check(selection.providerKey(), selection.movieId(), selection.episodeId());
        if (result != MovieSelectionCheck.Result.VALID) {
            throw new InvalidSelectionException(result == MovieSelectionCheck.Result.MOVIE_NOT_FOUND
                    ? "The chosen movie does not exist." : "The chosen episode does not exist.");
        }
    }

    // Creates the room, the creator's reserved seat and the first playback state, or nothing at all.
    public CreatedRoom create(UUID hostUserId, Visibility visibility, MovieSelection selection) {
        // The provider is asked before any transaction opens, so a slow provider never holds a database connection.
        if (selection != null) {
            validateSelection(selection);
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

    // ---- the realtime side: a WebSocket connection comes, goes, or sends a command (api.md §3, watch-party.md §4 and §6) ----

    // A connection that has authenticated is attached to the member's seat. Under the room lock the member becomes CONNECTED through this
    // connection (and only this one may act for them from now on), the reservation and the empty-room clock are cleared, and if the room
    // awaits a Host this user becomes it (the first to attach wins: the others find a Host already). If the member was connected from
    // another device, that connection is replaced: its id is returned so it can be told and closed.
    public AttachedConnection attach(UUID userId, UUID roomId, UUID connectionId) {
        RoomOutcome<AttachWork> outcome = operations.run(roomId, (room, now) -> attachLocked(room, userId, connectionId, now));
        return switch (outcome) {
            case RoomOutcome.Done<AttachWork> done -> {
                AttachWork work = done.value();
                if (!work.wasConnected()) {
                    events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_RECONNECTED, connectionId));
                }
                if (work.becameHost()) {
                    events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.HOST_CHANGED, connectionId));
                }
                yield new AttachedConnection(work.snapshot(), work.replacedConnectionId());
            }
            case RoomOutcome.Ended<AttachWork> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<AttachWork> gone -> throw new RoomNotFoundException();
        };
    }

    private record AttachWork(RoomSnapshot snapshot, UUID replacedConnectionId, boolean wasConnected, boolean becameHost) {
    }

    // Runs inside the frame's transaction, with the room locked and up to date: a reservation that ran out is already EXPIRED here, so
    // such a member is refused and must Join again.
    private AttachWork attachLocked(WatchRoom room, UUID userId, UUID connectionId, Instant now) {
        RoomMembership member = memberships.findByRoomIdAndUserId(room.getId(), userId)
                .filter(candidate -> holdsASeat(candidate, now))
                .orElseThrow(MembershipRequiredException::new);
        boolean wasConnected = member.getStatus() == MembershipStatus.CONNECTED;
        UUID replaced = wasConnected ? member.getConnectionId() : null;
        member.attach(connectionId, now);

        // REST Join never makes a Host; only a connection does, and only while nobody holds the room (FR-HOST-07).
        boolean becameHost = room.getHostUserId() == null;
        if (becameHost) {
            room.changeHost(userId);
        }
        return new AttachWork(snapshotLocked(room, userId, now), replaced, wasConnected, becameHost);
    }

    // A connection was lost or closed. Only the member's current connection counts: a late "closed" from one that was replaced (or from a
    // member who has left or been removed) changes nothing, or it would mark the new connection as lost.
    public void detach(UUID userId, UUID roomId, UUID connectionId) {
        RoomOutcome<DetachWork> outcome = operations.run(roomId, (room, now) -> {
            Optional<RoomMembership> member = memberships.findByRoomIdAndUserId(room.getId(), userId);
            if (member.isEmpty() || !connectionId.equals(member.get().getConnectionId())) {
                return new DetachWork(false, null);
            }
            member.get().detach(now, policy);
            // Nobody holds the remote now: the playback stops where it had got to, so the room starts again together, from that point.
            PlaybackState paused = userId.equals(room.getHostUserId()) ? pausePlayback(room, now) : null;
            return new DetachWork(true, paused);
        });
        // A room that ended or is gone has nobody left to tell; the frame has already announced an ending of its own.
        if (outcome instanceof RoomOutcome.Done<DetachWork> done && done.value().detached()) {
            events.publishEvent(new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_DISCONNECTED, connectionId));
            if (done.value().paused() != null) {
                events.publishEvent(new RoomEvent.PlaybackUpdated(roomId, done.value().paused()));
            }
        }
    }

    private record DetachWork(boolean detached, PlaybackState paused) {
    }

    // Stops a playback that is running, at the position it has reached (a system pause: the version goes up by one like any change).
    // Null when it was not playing, so there is nothing to tell.
    private PlaybackState pausePlayback(WatchRoom room, Instant now) {
        RoomPlaybackState row = playbackStates.findById(room.getId()).orElseThrow();
        PlaybackState current = row.toState();
        if (current.status() != PlaybackStatus.PLAYING) {
            return null;
        }
        PlaybackState paused = PlaybackRules.apply(current, new PlaybackCommand(PlaybackCommand.Action.PAUSE, current.version(), null, null), now);
        row.update(paused);
        return paused;
    }

    // The Host changes the shared playback. The permission is checked under the room lock: the sender must be the connected Host AND
    // the command must come over the member's current connection (a replaced one is refused). A movie chosen by SELECT is checked with
    // the provider before the transaction, and the rules (including the version) are applied under the lock.
    public PlaybackState playbackCommand(UUID userId, UUID roomId, UUID connectionId, PlaybackCommand command) {
        if (command.action() == PlaybackCommand.Action.SELECT && command.selection() != null) {
            try {
                validateSelection(command.selection());
            } catch (InvalidSelectionException e) {
                throw e;
            } catch (RuntimeException e) {
                // Whatever went wrong asking the provider, the movie could not be checked: that is not the same as "no such movie".
                throw new SelectionCheckUnavailableException(e);
            }
        }
        RoomOutcome<PlaybackState> outcome = operations.run(roomId, (room, now) -> {
            requireConnectedHost(room, userId, now);
            RoomMembership host = memberships.findByRoomIdAndUserId(room.getId(), userId).orElseThrow();
            if (!connectionId.equals(host.getConnectionId())) {
                throw new SessionReplacedException();
            }
            RoomPlaybackState row = playbackStates.findById(room.getId()).orElseThrow();
            PlaybackState next = PlaybackRules.apply(row.toState(), command, now);
            row.update(next);
            return next;
        });
        return switch (outcome) {
            case RoomOutcome.Done<PlaybackState> done -> {
                events.publishEvent(new RoomEvent.PlaybackUpdated(roomId, done.value()));
                yield done.value();
            }
            case RoomOutcome.Ended<PlaybackState> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<PlaybackState> gone -> throw new RoomNotFoundException();
        };
    }

}
