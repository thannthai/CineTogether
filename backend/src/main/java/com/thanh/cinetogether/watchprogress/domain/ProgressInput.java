package com.thanh.cinetogether.watchprogress.domain;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * What a client says about how far a user has watched, checked. The texts are shown back to their owner only (the title and the poster
 * of the movie), so they are limited and kept free of control characters, and the poster must be an https link.
 */
public record ProgressInput(String providerKey, String movieId, String episodeId, long positionMs, long durationMs, String title,
                            String originalTitle, String posterUrl, String episodeTitle) {

    static final long MAX_DURATION_MS = 24L * 60 * 60 * 1000;
    // A player may report a position a moment past the end; further than this the client is wrong.
    static final long END_TOLERANCE_MS = 5_000;

    public static ProgressInput validated(String providerKey, String movieId, String episodeId, long positionMs, long durationMs, String title,
                                          String originalTitle, String posterUrl, String episodeTitle) {
        if (durationMs <= 0 || durationMs > MAX_DURATION_MS) {
            throw new InvalidProgressException("'durationMs' must be between 1 millisecond and 24 hours.");
        }
        if (positionMs < 0) {
            throw new InvalidProgressException("'positionMs' must not be negative.");
        }
        if (positionMs > durationMs + END_TOLERANCE_MS) {
            throw new InvalidProgressException("'positionMs' must not be past the end of the movie.");
        }
        return new ProgressInput(
                required("providerKey", providerKey, 50),
                required("movieId", movieId, 255),
                required("episodeId", episodeId, 255),
                Math.min(positionMs, durationMs),
                durationMs,
                required("title", title, 300),
                optional("originalTitle", originalTitle, 300),
                poster(posterUrl),
                optional("episodeTitle", episodeTitle, 200));
    }

    private static String required(String field, String value, int max) {
        String text = optional(field, value, max);
        if (text == null) {
            throw new InvalidProgressException("'" + field + "' is required.");
        }
        return text;
    }

    // Trimmed; blank means not given. Counted in characters, not in UTF-16 units.
    private static String optional(String field, String value, int max) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) > max) {
            throw new InvalidProgressException("'" + field + "' is too long (at most " + max + " characters).");
        }
        if (text.codePoints().anyMatch(Character::isISOControl)) {
            throw new InvalidProgressException("'" + field + "' must not contain control characters.");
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
                throw new InvalidProgressException("'posterUrl' must be an https link.");
            }
        } catch (URISyntaxException e) {
            throw new InvalidProgressException("'posterUrl' must be an https link.");
        }
        return text;
    }

}
