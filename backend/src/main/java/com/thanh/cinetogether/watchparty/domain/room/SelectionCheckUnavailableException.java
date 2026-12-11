package com.thanh.cinetogether.watchparty.domain.room;

/** The chosen movie could not be checked now because the movie provider could not be asked. */
public class SelectionCheckUnavailableException extends RuntimeException {

    public SelectionCheckUnavailableException(Throwable cause) {
        super("The movie provider is not available right now.", cause);
    }

}
