package com.thanh.cinetogether.viewing.web;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.thanh.cinetogether.viewing.domain.InvalidViewingException;

@RestControllerAdvice
class ViewingExceptionHandler {

    @ExceptionHandler(InvalidViewingException.class)
    ProblemDetail invalid(InvalidViewingException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", "VALIDATION_ERROR");
        return problem;
    }

}
