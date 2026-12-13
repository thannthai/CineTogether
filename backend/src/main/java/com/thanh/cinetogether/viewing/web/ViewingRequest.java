package com.thanh.cinetogether.viewing.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// What must be there is checked here; what the values may be (lengths, the poster link, the seconds) is a rule of the domain, in ViewingInput.
// The user is never part of it: it is the token's subject.
record ViewingRequest(@NotBlank String providerKey, @NotBlank String movieId, @NotBlank String title, String originalTitle, String posterUrl,
                      Integer releaseYear, String type, @NotNull Integer seconds, @NotNull Integer sessionSeconds) {
}
