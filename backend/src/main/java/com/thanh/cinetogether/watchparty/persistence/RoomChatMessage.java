package com.thanh.cinetogether.watchparty.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// One chat message of a room. Append-only: it is never changed, only deleted with the room's chat (database.md §3.5).
@Entity
@Table(name = "room_chat_messages")
public class RoomChatMessage {

    // The database numbers the messages (BIGINT IDENTITY); the number also tells the order of messages sent in the same instant.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "room_id", nullable = false)
    private UUID roomId;

    @Column(name = "sender_user_id", nullable = false)
    private UUID senderUserId;

    @Column(nullable = false, length = 1000)
    private String content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RoomChatMessage() {
    }

    public static RoomChatMessage create(UUID roomId, UUID senderUserId, String content, Instant now) {
        RoomChatMessage message = new RoomChatMessage();
        message.roomId = roomId;
        message.senderUserId = senderUserId;
        message.content = content;
        message.createdAt = now;
        return message;
    }

    public Long getId() {
        return id;
    }

    public UUID getRoomId() {
        return roomId;
    }

    public UUID getSenderUserId() {
        return senderUserId;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

}
