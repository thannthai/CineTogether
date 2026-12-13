package com.thanh.cinetogether.watchprogress.domain;

/** The progress a client sent breaks a rule; the message says which field, never the value. */
public class InvalidProgressException extends RuntimeException {

    public InvalidProgressException(String message) {
        super(message);
    }

}
