package com.thanh.cinetogether.watchparty.domain.playback;

import java.util.Objects;

// The movie (and episode, for a series) a room is watching, by the provider's own identifiers.
public record MovieSelection(String providerKey, String movieId, String episodeId) {

    public MovieSelection {
        Objects.requireNonNull(providerKey, "providerKey");
        Objects.requireNonNull(movieId, "movieId");
    }

}
