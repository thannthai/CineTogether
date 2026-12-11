package com.thanh.cinetogether.watchparty.domain.playback;

/** The command makes no sense for the playback as it is (nothing chosen yet, a missing or negative position...). */
public class InvalidPlaybackCommandException extends RuntimeException {

    public InvalidPlaybackCommandException(String message) {
        super(message);
    }

}
