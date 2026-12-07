package com.thanh.cinetogether.watchparty.domain.room;

/** The member a Host-only operation is aimed at cannot be the target (not in this room, not eligible, or the Host themself). */
public class InvalidTargetException extends RuntimeException {

    public InvalidTargetException() {
        super("The chosen member cannot be used for this.");
    }

}
