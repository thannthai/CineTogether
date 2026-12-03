package com.thanh.cinetogether.watchparty.domain.room;

/** Every slot of the room is taken, by a connected member or by a reservation still held. */
public class RoomFullException extends RuntimeException {

    public RoomFullException() {
        super("The room is full.");
    }

}
