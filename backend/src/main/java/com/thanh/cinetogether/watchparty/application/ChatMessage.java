package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;
import java.util.UUID;

/** A chat message as it is shown to the room: the sender's current display name is looked up, not stored with the message. */
public record ChatMessage(long id, UUID senderUserId, String senderDisplayName, String content, Instant createdAt) {
}
