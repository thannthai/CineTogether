package com.thanh.cinetogether.watchparty.web;

import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// Everything is optional: no visibility means PRIVATE, no selection means a room without a movie yet.
record CreateRoomRequest(Visibility visibility, SelectionRequest selection) {

    record SelectionRequest(String providerKey, String movieId, String episodeId) {
    }

    Visibility visibilityOrDefault() {
        return visibility == null ? Visibility.PRIVATE : visibility;
    }

    // Null when no movie is chosen. A selection must name at least the provider and the movie.
    MovieSelection movieSelection() {
        if (selection == null) {
            return null;
        }
        if (isBlank(selection.providerKey()) || isBlank(selection.movieId())) {
            throw new InvalidSelectionException("A selection needs a providerKey and a movieId.");
        }
        return new MovieSelection(selection.providerKey(), selection.movieId(),
                isBlank(selection.episodeId()) ? null : selection.episodeId());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

}
