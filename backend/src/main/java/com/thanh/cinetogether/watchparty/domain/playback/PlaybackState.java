package com.thanh.cinetogether.watchparty.domain.playback;

import java.time.Duration;
import java.time.Instant;

/**
 * The authoritative shared playback of a room (watch-party.md §6.1): what is chosen, whether it plays, where it is at
 * {@code referenceAt}, and the version that orders the changes. While playing, the position moves on with the clock.
 */
public record PlaybackState(MovieSelection selection, PlaybackStatus status, long positionMs, Instant referenceAt, long version) {

    // Where the playback should be at {@code now}: the reference position, plus the time gone by while it plays.
    public long expectedPositionMs(Instant now) {
        if (status != PlaybackStatus.PLAYING) {
            return positionMs;
        }
        long elapsed = Duration.between(referenceAt, now).toMillis();
        return positionMs + Math.max(0, elapsed);
    }

}
