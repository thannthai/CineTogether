package com.thanh.cinetogether.watchparty.application;

import java.time.Instant;

import com.thanh.cinetogether.watchparty.persistence.WatchRoom;

/** What an operation does to a room, run by {@link RoomOperations} once the room is locked and found active. */
@FunctionalInterface
public interface RoomAction<T> {

    T apply(WatchRoom room, Instant now);

}
