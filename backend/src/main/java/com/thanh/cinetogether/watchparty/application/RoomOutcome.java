package com.thanh.cinetogether.watchparty.application;

import com.thanh.cinetogether.watchparty.domain.room.EndReason;

/**
 * How an operation on a room turned out. A refusal is a value, not an exception: an exception thrown inside the
 * transaction would roll back the ENDED a room may have just been given (watch-party.md §7.4).
 */
public sealed interface RoomOutcome<T> {

    /** The operation ran; this is what it returned. */
    record Done<T>(T value) implements RoomOutcome<T> {
    }

    /** The room has ended (now or before): nothing was done. */
    record Ended<T>(EndReason reason) implements RoomOutcome<T> {
    }

    record NotFound<T>() implements RoomOutcome<T> {
    }

}
