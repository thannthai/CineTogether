package com.thanh.cinetogether.watchparty.domain.room;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

// The limits of a room: its time limits and how many members it holds (requirements FR-ROOM-03, FR-ROOM-10, FR-ROOM-11,
// FR-CONN-01).
public record RoomPolicy(Duration maxLifetime, Duration emptyTimeout, Duration reconnectGrace, int capacity) {

    public static RoomPolicy standard() {
        return new RoomPolicy(Duration.ofHours(4), Duration.ofMinutes(15), Duration.ofSeconds(30), 6);
    }

    public Instant expiresAt(Instant createdAt) {
        return createdAt.plus(maxLifetime);
    }

    public Instant reconnectDeadline(Instant now) {
        return now.plus(reconnectGrace);
    }

    public Instant emptyDeadline(Instant emptySince) {
        return emptySince.plus(emptyTimeout);
    }

    // Why the room has run out of time at `now`, if it has. emptySince is null while someone is connected.
    public Optional<EndReason> expiredReason(Instant expiresAt, Instant emptySince, Instant now) {
        boolean lifetimeOver = !expiresAt.isAfter(now);
        Instant emptyDeadline = emptySince == null ? null : emptyDeadline(emptySince);
        boolean emptyOver = emptyDeadline != null && !emptyDeadline.isAfter(now);

        if (lifetimeOver && emptyOver) {
            // The deadline reached first decides; the maximum lifetime wins a tie (watch-party.md §7.4).
            return Optional.of(emptyDeadline.isBefore(expiresAt) ? EndReason.EMPTY_TIMEOUT : EndReason.MAX_LIFETIME);
        }
        if (lifetimeOver) {
            return Optional.of(EndReason.MAX_LIFETIME);
        }
        if (emptyOver) {
            return Optional.of(EndReason.EMPTY_TIMEOUT);
        }
        return Optional.empty();
    }

}
