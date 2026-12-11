package com.thanh.cinetogether.watchparty.domain.room;

/** The connection that sent the command is no longer the member's active one (another device took over). */
public class SessionReplacedException extends RuntimeException {

    public SessionReplacedException() {
        super("This connection has been replaced by another one.");
    }

}
