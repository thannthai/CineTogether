package com.thanh.cinetogether.watchparty.domain.playback;

import java.time.Duration;
import java.time.Instant;

/**
 * The authoritative shared playback of a room (watch-party.md §6.1): what is chosen, whether it plays, where it is at
 * {@code referenceAt}, and the version that orders the changes. While playing, the position moves on with the clock.
 */
public record PlaybackState(MovieSelection selection, PlaybackStatus status, long positionMs, Instant referenceAt, long version) {

    /** The furthest position a playback may be at: 24 hours, far past any movie. A SEEK beyond it is refused, so the position can never overflow. */
    public static final long MAX_POSITION_MS = Duration.ofHours(24).toMillis();

    // Where the playback should be at {@code now}: the reference position, plus the time gone by while it plays.
    public long expectedPositionMs(Instant now) {
        if (status != PlaybackStatus.PLAYING) {
            return positionMs;
        }
        long elapsed = Duration.between(referenceAt, now).toMillis();
        // Both parts are held to the limit first, so even a position stored before the limit existed cannot overflow into a negative one.
        long base = Math.min(positionMs, MAX_POSITION_MS);
        long moved = Math.min(Math.max(0, elapsed), MAX_POSITION_MS);
        return Math.min(MAX_POSITION_MS, base + moved);
    }

}
