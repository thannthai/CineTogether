package com.thanh.cinetogether.watchparty.web;

import java.net.URI;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.ratelimit.RateLimitedException;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidInviteException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidPagingException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidTargetException;
import com.thanh.cinetogether.watchparty.domain.room.MediaUnavailableException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomBusyException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

@RestControllerAdvice
class WatchPartyExceptionHandler {

    @ExceptionHandler(InvalidSelectionException.class)
    ProblemDetail invalidSelection(InvalidSelectionException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), "INVALID_SELECTION");
    }

    @ExceptionHandler(InvalidInviteException.class)
    ProblemDetail invalidInvite(InvalidInviteException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), "INVALID_INVITE");
    }

    @ExceptionHandler(RoomFullException.class)
    ProblemDetail roomFull(RoomFullException exception) {
        return problem(HttpStatus.CONFLICT, exception.getMessage(), "ROOM_FULL");
    }

    @ExceptionHandler(RoomEndedException.class)
    ProblemDetail roomEnded(RoomEndedException exception) {
        return problem(HttpStatus.GONE, exception.getMessage(), "ROOM_ENDED");
    }

    @ExceptionHandler(RoomNotFoundException.class)
    ProblemDetail roomNotFound(RoomNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), "ROOM_NOT_FOUND");
    }

    @ExceptionHandler(MembershipRequiredException.class)
    ProblemDetail membershipRequired(MembershipRequiredException exception) {
        return problem(HttpStatus.FORBIDDEN, exception.getMessage(), "MEMBERSHIP_REQUIRED");
    }

    @ExceptionHandler(HostOnlyException.class)
    ProblemDetail hostOnly(HostOnlyException exception) {
        return problem(HttpStatus.FORBIDDEN, exception.getMessage(), "HOST_ONLY");
    }

    @ExceptionHandler(InvalidTargetException.class)
    ProblemDetail invalidTarget(InvalidTargetException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), "INVALID_TARGET");
    }

    // A room held for too long by others: the same answer as a database that does not answer in time (the caller retries in a moment).
    @ExceptionHandler(RoomBusyException.class)
    ProblemDetail roomBusy(RoomBusyException exception) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(), "SERVICE_UNAVAILABLE");
    }

    @ExceptionHandler(MediaUnavailableException.class)
    ProblemDetail mediaUnavailable(MediaUnavailableException exception) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(), "MEDIA_UNAVAILABLE");
    }

    @ExceptionHandler(InvalidPagingException.class)
    ProblemDetail invalidPaging(InvalidPagingException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), "VALIDATION_ERROR");
    }

    // 429 with how long to wait, in the standard Retry-After header (whole seconds).
    @ExceptionHandler(RateLimitedException.class)
    ResponseEntity<ProblemDetail> rateLimited(RateLimitedException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(problem(HttpStatus.TOO_MANY_REQUESTS, exception.getMessage(), "RATE_LIMITED"));
    }

    // The error format of docs/design/api.md §1.2: a problem+json body with a stable machine-readable code.
    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", code);
        return problem;
    }

}
