package com.thanh.cinetogether.watchparty.domain.playback;

/** The command was made against an older version of the playback than the room has now; the client must resynchronize. */
public class StalePlaybackVersionException extends RuntimeException {

    private final long currentVersion;

    public StalePlaybackVersionException(long currentVersion) {
        super("The playback has changed since you last saw it.");
        this.currentVersion = currentVersion;
    }

    public long getCurrentVersion() {
        return currentVersion;
    }

}
