package com.thanh.cinetogether.viewing.domain;

/** How many movies the list of the most watched may hold. */
public final class TrendingLimit {

    public static final int DEFAULT = 14;
    public static final int MAX = 50;

    private TrendingLimit() {
    }

    public static int validated(int limit) {
        if (limit < 1 || limit > MAX) {
            throw new InvalidViewingException("'limit' must be between 1 and " + MAX + ".");
        }
        return limit;
    }

}
