package com.thanh.cinetogether.watchparty.application;

import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;

/**
 * Something that happened to a room and that the people connected to it should hear about. The application publishes these only
 * after the transaction that caused them has committed (watch-party.md §7.4: commit, then broadcast), and knows nothing about who
 * listens: the WebSocket layer does.
 */
public sealed interface RoomEvent {

    UUID roomId();

    /** Why a room's members or Host changed (the reasons of ROOM_CHANGED, api.md §3.4). */
    enum Reason {
        MEMBER_JOINED,
        MEMBER_LEFT,
        MEMBER_EXPIRED,
        MEMBER_DISCONNECTED,
        MEMBER_RECONNECTED,
        HOST_CHANGED,
        MEMBER_REMOVED
    }

    /** Why a member's connection must go. */
    enum Departure {
        LEFT,
        KICKED
    }

    /** Members or the Host changed: the clients read the snapshot again. {@code exceptConnectionId} is the connection that caused it, if it needs no telling. */
    record RoomChanged(UUID roomId, Reason reason, UUID exceptConnectionId) implements RoomEvent {

        public RoomChanged(UUID roomId, Reason reason) {
            this(roomId, reason, null);
        }

    }

    /** The shared playback changed. */
    record PlaybackUpdated(UUID roomId, PlaybackState state) implements RoomEvent {
    }

    /** A chat message was accepted and stored: everyone connected to the room reads it. */
    record ChatPosted(UUID roomId, ChatMessage message) implements RoomEvent {
    }

    /** A member's reservation ran out, so they no longer hold a seat: their place in the room's call (if they kept one) must go too. */
    record MemberExpired(UUID roomId, UUID userId) implements RoomEvent {
    }

    /** The room is over: every connection to it is told and closed. */
    record RoomEnded(UUID roomId, EndReason reason) implements RoomEvent {
    }

    /** A user is no longer a member (left, or removed by the Host): their connection to the room is closed. */
    record MemberRemoved(UUID roomId, UUID userId, Departure departure) implements RoomEvent {
    }

}
