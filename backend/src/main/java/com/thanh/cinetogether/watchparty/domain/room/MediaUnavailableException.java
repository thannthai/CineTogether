package com.thanh.cinetogether.watchparty.domain.room;

/** The media server is not set up, so there is no call to join. */
public class MediaUnavailableException extends RuntimeException {

    public MediaUnavailableException() {
        super("Camera and microphone are not available right now.");
    }

}
