package com.thanh.cinetogether.catalog;

import org.springframework.stereotype.Component;

import com.thanh.cinetogether.catalog.application.Catalog;
import com.thanh.cinetogether.catalog.domain.MovieNotFoundException;
import com.thanh.cinetogether.catalog.domain.movie.MovieDetail;

/** Public API of the catalog module for other modules: does a chosen movie (and episode) exist at the provider? */
@Component
public class MovieSelectionCheck {

    public enum Result {
        VALID,
        MOVIE_NOT_FOUND,
        EPISODE_NOT_FOUND
    }

    private final Catalog catalog;

    MovieSelectionCheck(Catalog catalog) {
        this.catalog = catalog;
    }

    // The episode is checked only when one is given. A provider failure is not an answer: it is thrown, so the caller
    // does not mistake "could not ask" for "no such movie".
    public Result check(String providerKey, String movieId, String episodeId) {
        MovieDetail movie;
        try {
            movie = catalog.detail(providerKey, movieId);
        } catch (MovieNotFoundException e) {
            return Result.MOVIE_NOT_FOUND;
        }
        boolean episodeUnknown = episodeId != null
                && movie.episodes().stream().noneMatch(episode -> episode.episodeId().equals(episodeId));
        return episodeUnknown ? Result.EPISODE_NOT_FOUND : Result.VALID;
    }

}
