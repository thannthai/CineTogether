package com.thanh.cinetogether.watchparty.web;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidInviteException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;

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

    // The error format of docs/design/api.md §1.2: a problem+json body with a stable machine-readable code.
    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", code);
        return problem;
    }

}
