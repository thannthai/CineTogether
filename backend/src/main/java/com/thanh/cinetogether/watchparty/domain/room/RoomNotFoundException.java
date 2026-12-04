package com.thanh.cinetogether.watchparty.domain.room;

/** No room has this id. */
public class RoomNotFoundException extends RuntimeException {

    public RoomNotFoundException() {
        super("The room does not exist.");
    }

}
