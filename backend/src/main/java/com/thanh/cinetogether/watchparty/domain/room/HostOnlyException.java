package com.thanh.cinetogether.watchparty.domain.room;

/** The operation is for the connected Host, and the caller is not (or not connected). */
public class HostOnlyException extends RuntimeException {

    public HostOnlyException() {
        super("Only the connected Host can do this.");
    }

}
