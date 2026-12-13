package com.thanh.cinetogether.viewing.domain;

/** What a player reported about a viewing breaks a rule; the message says which field, never the value. */
public class InvalidViewingException extends RuntimeException {

    public InvalidViewingException(String message) {
        super(message);
    }

}
