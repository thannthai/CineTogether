package com.thanh.cinetogether.viewing.web;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.viewing.application.TrendingMovie;
import com.thanh.cinetogether.viewing.application.Viewing;
import com.thanh.cinetogether.viewing.application.WatchStats;
import com.thanh.cinetogether.viewing.domain.TrendingLimit;
import com.thanh.cinetogether.viewing.domain.ViewingInput;

import jakarta.validation.Valid;

/** What users watch (docs/design/api.md §2.6). The user is always the token's subject, never something the client sends. */
@RestController
class ViewingController {

    record TrendingResponse(List<TrendingMovie> items) {
    }

    private final Viewing viewing;
    private final Clock clock;

    ViewingController(Viewing viewing, Clock clock) {
        this.viewing = viewing;
        this.clock = clock;
    }

    @PostMapping("/api/v1/me/viewing")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void report(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ViewingRequest request) {
        ViewingInput input = ViewingInput.validated(request.providerKey(), request.movieId(), request.title(), request.originalTitle(),
                request.posterUrl(), request.releaseYear(), request.type(), request.seconds(), request.sessionSeconds());
        viewing.record(UUID.fromString(jwt.getSubject()), input, Instant.now(clock));
    }

    @GetMapping("/api/v1/me/watch-stats")
    WatchStats stats(@AuthenticationPrincipal Jwt jwt) {
        return viewing.stats(UUID.fromString(jwt.getSubject()), Instant.now(clock));
    }

    // Public: it holds the count of people per movie and nothing about who they are.
    @GetMapping("/api/v1/trending")
    TrendingResponse trending(@RequestParam(defaultValue = "" + TrendingLimit.DEFAULT) int limit) {
        return new TrendingResponse(viewing.trending(TrendingLimit.validated(limit)));
    }

}
