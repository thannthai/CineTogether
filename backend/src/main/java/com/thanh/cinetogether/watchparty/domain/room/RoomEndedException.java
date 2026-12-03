package com.thanh.cinetogether.watchparty.domain.room;

/** The room has ended, now or before; the reason says why. */
public class RoomEndedException extends RuntimeException {

    private final EndReason reason;

    public RoomEndedException(EndReason reason) {
        super("The room has ended.");
        this.reason = reason;
    }

    public EndReason getReason() {
        return reason;
    }

}
