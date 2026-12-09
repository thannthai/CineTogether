package com.thanh.cinetogether.watchparty.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * What the public queries read of a room, and nothing more: never the invitation code, the Host's or any member's id, or any
 * member's name but the Host's. A row cannot carry what the query does not select.
 */
public record PublicRoomRow(UUID roomId, Instant createdAt, String status, String endReason, Instant expiresAt, Instant emptySince,
                            String providerKey, String movieId, String episodeId, int participantCount, String hostDisplayName) {
}
