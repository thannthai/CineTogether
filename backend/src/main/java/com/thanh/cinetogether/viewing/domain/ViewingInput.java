package com.thanh.cinetogether.viewing.domain;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * What a player tells about a viewing: which movie (with what is needed to show it in the list of the most watched), how many seconds it
 * played since its last report, and how many it has played in this viewing so far. The texts are shown to everybody in the list, so they
 * are limited and kept free of control characters, and the poster must be an https link.
 */
public record ViewingInput(String providerKey, String movieId, String title, String originalTitle, String posterUrl, Integer releaseYear,
                           String type, int seconds, int sessionSeconds) {

    // A movie counts as seen after this much real playing in one viewing.
    static final int VIEW_SECONDS = 30;
    static final int MAX_SECONDS = 24 * 60 * 60;

    // The year and the type of the movie are not told.
    public static ViewingInput validated(String providerKey, String movieId, String title, String originalTitle, String posterUrl, int seconds,
                                         int sessionSeconds) {
        return validated(providerKey, movieId, title, originalTitle, posterUrl, null, null, seconds, sessionSeconds);
    }

    public static ViewingInput validated(String providerKey, String movieId, String title, String originalTitle, String posterUrl,
                                         Integer releaseYear, String type, int seconds, int sessionSeconds) {
        if (seconds < 0 || seconds > MAX_SECONDS) {
            throw new InvalidViewingException("'seconds' must be between 0 and 24 hours.");
        }
        if (sessionSeconds < 0 || sessionSeconds > MAX_SECONDS) {
            throw new InvalidViewingException("'sessionSeconds' must be between 0 and 24 hours.");
        }
        return new ViewingInput(required("providerKey", providerKey, 50), required("movieId", movieId, 255), required("title", title, 300),
                optional("originalTitle", originalTitle, 300), poster(posterUrl), year(releaseYear), type(type), seconds, sessionSeconds);
    }

    // The movie has been played long enough in this viewing to count as seen.
    public boolean countsAsView() {
        return sessionSeconds >= VIEW_SECONDS;
    }

    private static String required(String field, String value, int max) {
        String text = optional(field, value, max);
        if (text == null) {
            throw new InvalidViewingException("'" + field + "' is required.");
        }
        return text;
    }

    private static String optional(String field, String value, int max) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) > max) {
            throw new InvalidViewingException("'" + field + "' is too long (at most " + max + " characters).");
        }
        if (text.codePoints().anyMatch(Character::isISOControl)) {
            throw new InvalidViewingException("'" + field + "' must not contain control characters.");
        }
        return text;
    }

    private static Integer year(Integer value) {
        if (value != null && (value < 1900 || value > 2100)) {
            throw new InvalidViewingException("'releaseYear' must be a year from 1900 to 2100.");
        }
        return value;
    }

    private static String type(String value) {
        String text = optional("type", value, 6);
        if (text != null && !text.equals("MOVIE") && !text.equals("SERIES")) {
            throw new InvalidViewingException("'type' must be MOVIE or SERIES.");
        }
        return text;
    }

    private static String poster(String value) {
        String text = optional("posterUrl", value, 1000);
        if (text == null) {
            return null;
        }
        try {
            URI uri = new URI(text);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                throw new InvalidViewingException("'posterUrl' must be an https link.");
            }
        } catch (URISyntaxException e) {
            throw new InvalidViewingException("'posterUrl' must be an https link.");
        }
        return text;
    }

}
