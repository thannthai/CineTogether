package com.thanh.cinetogether.watchparty.domain.room;

/** The page or the size asked for is out of range. */
public class InvalidPagingException extends RuntimeException {

    public InvalidPagingException(String message) {
        super(message);
    }

}
