package com.thanh.cinetogether.watchprogress.persistence;

import java.time.Instant;

/** How far a user got in one movie: the episode, the position, and what is needed to show it in the list. */
public record SavedProgress(String providerKey, String movieId, String episodeId, String episodeTitle, long positionMs, long durationMs,
                            String title, String originalTitle, String posterUrl, Instant updatedAt) {
}
