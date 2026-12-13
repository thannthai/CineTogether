package com.thanh.cinetogether.watchprogress.domain;

/** What is worth remembering about a position (FR-MOV-06): the first seconds are not, the end of the movie is not. */
public final class ProgressRules {

    // Below this a viewer has barely started: there is nothing to continue from.
    static final long MIN_POSITION_MS = 30_000;
    // From this share of the duration on, the movie counts as watched to its end (the credits do not need to be watched).
    static final int FINISHED_PERCENT = 95;

    public enum Decision {
        /** Too early: nothing is saved and what was saved stays. */
        IGNORE,
        SAVE,
        /** Watched to the end: the entry leaves the list. */
        FINISHED
    }

    // The list of "continue watching" for the home page; at most as many as are kept.
    public static final int DEFAULT_LIMIT = 12;
    public static final int MAX_LIMIT = 50;

    private ProgressRules() {
    }

    public static int validatedLimit(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidProgressException("'limit' must be between 1 and " + MAX_LIMIT + ".");
        }
        return limit;
    }

    public static Decision decide(long positionMs, long durationMs) {
        // Whole numbers only (no rounding): position / duration >= 95 / 100.
        if (positionMs * 100 >= durationMs * FINISHED_PERCENT) {
            return Decision.FINISHED;
        }
        return positionMs < MIN_POSITION_MS ? Decision.IGNORE : Decision.SAVE;
    }

}
