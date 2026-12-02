package com.thanh.cinetogether.watchparty.domain.playback;

/** The chosen movie or episode does not exist at the provider. */
public class InvalidSelectionException extends RuntimeException {

    public InvalidSelectionException(String message) {
        super(message);
    }

}
