package com.thanh.cinetogether.watchparty.domain.room;

import java.time.Instant;

/** The empty-room clock of a room: since when nobody has been connected (watch-party.md §3 and §7.4, step 3). */
public final class EmptyRoomClock {

    private EmptyRoomClock() {
    }

    // The new empty_since: null while somebody is connected; otherwise the moment the room became empty, which stays as it
    // was while the room remains empty.
    public static Instant next(Instant currentEmptySince, boolean someoneConnected, Instant now) {
        if (someoneConnected) {
            return null;
        }
        return currentEmptySince != null ? currentEmptySince : now;
    }

}
