package com.thanh.cinetogether.watchprogress.web;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.thanh.cinetogether.watchprogress.application.ProgressNotFoundException;
import com.thanh.cinetogether.watchprogress.domain.InvalidProgressException;

@RestControllerAdvice
class WatchProgressExceptionHandler {

    @ExceptionHandler(InvalidProgressException.class)
    ProblemDetail invalid(InvalidProgressException exception) {
        return problem(HttpStatus.BAD_REQUEST, exception.getMessage(), "VALIDATION_ERROR");
    }

    @ExceptionHandler(ProgressNotFoundException.class)
    ProblemDetail notFound(ProgressNotFoundException exception) {
        return problem(HttpStatus.NOT_FOUND, exception.getMessage(), "PROGRESS_NOT_FOUND");
    }

    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", code);
        return problem;
    }

}
