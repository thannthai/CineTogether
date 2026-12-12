package com.thanh.cinetogether.config;

import java.net.URI;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * The answer for a database that does not answer (api.md §1.2, {@code SERVICE_UNAVAILABLE}): a fault of the service for a while, so 503
 * with a stable code. The text of the cause names hosts and pools and is never sent. The same answer is given from the error handler of
 * the controllers and from the filter that runs before them.
 */
final class DatabaseUnavailable {

    private DatabaseUnavailable() {
    }

    // Only a database out of reach: no connection in time, or a transaction that could not start. Other data errors are bugs.
    static boolean is(Exception exception) {
        return exception instanceof CannotCreateTransactionException || exception instanceof DataAccessResourceFailureException;
    }

    static ProblemDetail problem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The service is temporarily unavailable.");
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", "SERVICE_UNAVAILABLE");
        return problem;
    }

}
