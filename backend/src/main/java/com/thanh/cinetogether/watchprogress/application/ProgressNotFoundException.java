package com.thanh.cinetogether.watchprogress.application;

/** The user has no saved progress for that movie. */
public class ProgressNotFoundException extends RuntimeException {

    public ProgressNotFoundException() {
        super("No saved progress for this movie.");
    }

}
