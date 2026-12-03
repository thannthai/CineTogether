package com.thanh.cinetogether.watchparty.domain.room;

/** No room has this invitation code. */
public class InvalidInviteException extends RuntimeException {

    public InvalidInviteException() {
        super("The invitation code is not valid.");
    }

}
