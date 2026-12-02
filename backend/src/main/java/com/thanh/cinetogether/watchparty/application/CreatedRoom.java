package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.room.Visibility;

/** What the creator gets back: enough to share the room and to know when it ends. */
public record CreatedRoom(UUID roomId, Visibility visibility, String inviteCode, Instant expiresAt) {
}
