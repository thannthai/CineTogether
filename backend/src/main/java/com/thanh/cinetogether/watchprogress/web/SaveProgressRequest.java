package com.thanh.cinetogether.watchprogress.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// What must be there is checked here; what the values may be (lengths, the position against the duration, the poster link) is a rule of the
// domain, in ProgressInput. The user is never part of it: it is the token's subject.
record SaveProgressRequest(@NotBlank String providerKey, @NotBlank String movieId, @NotBlank String episodeId, @NotNull Long positionMs,
                           @NotNull Long durationMs, @NotBlank String title, String originalTitle, String posterUrl, String episodeTitle) {
}
