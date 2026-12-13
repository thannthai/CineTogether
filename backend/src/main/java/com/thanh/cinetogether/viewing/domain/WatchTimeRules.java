package com.thanh.cinetogether.viewing.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * The watch time of a user (FR-MOV-08): the seconds the player says the video really played, held to what is possible. The player counts
 * the time it plays and not the position it reaches, so seeking adds nothing; the figure is the player's own, so the server limits it.
 */
public final class WatchTimeRules {

    // The player reports every 10 seconds; a beat claims at most this much.
    public static final int MAX_BEAT_SECONDS = 30;
    // Timers and clocks are not exact: a beat may claim this much more than the time that has gone by since the last one.
    static final int TOLERANCE_SECONDS = 2;
    public static final int MAX_DAY_SECONDS = 24 * 60 * 60;

    private WatchTimeRules() {
    }

    // The seconds credited for a beat: what it says, at most a beat, and no more than the time since the last beat of this user (plus the
    // tolerance), so reporting faster than time passes gains nothing. The first beat of a user has nothing to be compared with.
    public static int credit(int reportedSeconds, Instant lastBeatAt, Instant now) {
        int claimed = Math.min(Math.max(reportedSeconds, 0), MAX_BEAT_SECONDS);
        if (lastBeatAt == null) {
            return claimed;
        }
        long passed = Math.max(0, Duration.between(lastBeatAt, now).getSeconds());
        return (int) Math.min(claimed, passed + TOLERANCE_SECONDS);
    }

    // A day holds at most twenty-four hours.
    public static int withinTheDay(int alreadyToday, int credit) {
        return Math.max(0, Math.min(credit, MAX_DAY_SECONDS - alreadyToday));
    }

}
