package com.thanh.cinetogether.watchprogress.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.watchprogress.application.WatchProgress;
import com.thanh.cinetogether.watchprogress.domain.ProgressInput;
import com.thanh.cinetogether.watchprogress.domain.ProgressRules;
import com.thanh.cinetogether.watchprogress.persistence.SavedProgress;

import jakarta.validation.Valid;

/** Continue watching (docs/design/api.md §2.5). The user is always the token's subject, never something the client sends. */
@RestController
@RequestMapping("/api/v1/me/watch-progress")
class WatchProgressController {

    record SaveResponse(WatchProgress.Outcome outcome) {
    }

    record ListResponse(List<SavedProgress> items) {
    }

    private final WatchProgress watchProgress;

    WatchProgressController(WatchProgress watchProgress) {
        this.watchProgress = watchProgress;
    }

    @PutMapping
    SaveResponse save(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SaveProgressRequest request) {
        ProgressInput input = ProgressInput.validated(request.providerKey(), request.movieId(), request.episodeId(), request.positionMs(),
                request.durationMs(), request.title(), request.originalTitle(), request.posterUrl(), request.episodeTitle());
        return new SaveResponse(watchProgress.save(UUID.fromString(jwt.getSubject()), input));
    }

    @GetMapping
    ListResponse list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "" + ProgressRules.DEFAULT_LIMIT) int limit) {
        return new ListResponse(watchProgress.list(UUID.fromString(jwt.getSubject()), limit));
    }

    @GetMapping("/{providerKey}/{movieId}")
    SavedProgress get(@AuthenticationPrincipal Jwt jwt, @PathVariable String providerKey, @PathVariable String movieId) {
        return watchProgress.get(UUID.fromString(jwt.getSubject()), providerKey, movieId);
    }

    @DeleteMapping("/{providerKey}/{movieId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String providerKey, @PathVariable String movieId) {
        watchProgress.remove(UUID.fromString(jwt.getSubject()), providerKey, movieId);
    }

}
