package com.thanh.cinetogether.watchparty.domain.playback;

/**
 * What the Host asks for (api.md §3.3, PLAYBACK_COMMAND). {@code expectedVersion} is the version the Host last saw; {@code selection}
 * is for SELECT and {@code positionMs} for SEEK, null otherwise.
 */
public record PlaybackCommand(Action action, long expectedVersion, MovieSelection selection, Long positionMs) {

    public enum Action {
        SELECT,
        PLAY,
        PAUSE,
        SEEK
    }

}
