package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;

/**
 * What anybody may see of a PUBLIC room (api.md §2.4, FR-PUB-05). A whitelist: it has no invitation code, no user or membership id,
 * no member's name but the Host's.
 */
public record PublicRoomSummary(UUID roomId, String hostDisplayName, MovieSelection selection, int participantCount, int capacity,
                                boolean available, Instant createdAt) {
}
