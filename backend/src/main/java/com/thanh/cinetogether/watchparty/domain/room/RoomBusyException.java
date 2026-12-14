package com.thanh.cinetogether.watchparty.domain.room;

/** The room was held by others for too long to wait for it (its row stayed locked): the caller may try again in a moment. */
public class RoomBusyException extends RuntimeException {

    public RoomBusyException() {
        super("The room is busy. Try again in a moment.");
    }

}
