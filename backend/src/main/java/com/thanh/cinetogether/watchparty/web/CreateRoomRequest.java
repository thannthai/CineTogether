package com.thanh.cinetogether.watchparty.web;

import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

// Everything is optional: no visibility means PRIVATE, no selection means a room without a movie yet. When a selection is given
// it must name at least the provider and the movie.
record CreateRoomRequest(Visibility visibility, @Valid SelectionRequest selection) {

    record SelectionRequest(@NotBlank String providerKey, @NotBlank String movieId, String episodeId) {
    }

    Visibility visibilityOrDefault() {
        return visibility == null ? Visibility.PRIVATE : visibility;
    }

    // Null when no movie is chosen. A blank episode means no episode.
    MovieSelection movieSelection() {
        if (selection == null) {
            return null;
        }
        String episode = selection.episodeId() == null || selection.episodeId().isBlank() ? null : selection.episodeId();
        return new MovieSelection(selection.providerKey(), selection.movieId(), episode);
    }

}
