package com.thanh.cinetogether.watchparty.application;

import java.util.UUID;

/**
 * What a user gets back from attaching a WebSocket connection to a room: the snapshot to send them, and the connection that this
 * one replaced, if the same user was already connected from elsewhere (it must be told and closed).
 */
public record AttachedConnection(RoomSnapshot snapshot, UUID replacedConnectionId) {
}
