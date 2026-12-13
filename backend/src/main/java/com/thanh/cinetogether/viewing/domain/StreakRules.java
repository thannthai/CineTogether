package com.thanh.cinetogether.viewing.domain;

import java.time.LocalDate;

/**
 * The streak of days on which a user watched (FR-MOV-08). A day counts once it holds a minute of watching; the streak is the number of such
 * days in a row, and the longest one is kept. A "day" is a day of the zone of the service (see Viewing), so it does not end in the middle
 * of the morning of the viewers.
 */
public final class StreakRules {

    // A day with less watching than this does not count (opening the player and closing it is not a day of watching).
    public static final int ACTIVE_DAY_SECONDS = 60;

    public record Streak(int current, int longest, LocalDate lastActiveDay) {
    }

    private StreakRules() {
    }

    // The moment a day starts to count: the watching of the day has just reached the minute, for the first time.
    public static boolean becomesActive(int secondsBefore, int secondsAfter) {
        return secondsBefore < ACTIVE_DAY_SECONDS && secondsAfter >= ACTIVE_DAY_SECONDS;
    }

    // Today has become an active day.
    public static Streak onActiveDay(Streak streak, LocalDate today) {
        LocalDate last = streak.lastActiveDay();
        if (last != null && !last.isBefore(today)) {
            // Counted already, or a last day in the future (the clock moved back): nothing to break or to add.
            return streak;
        }
        int current = last != null && last.plusDays(1).equals(today) ? streak.current() + 1 : 1;
        return new Streak(current, Math.max(streak.longest(), current), today);
    }

    // The streak as it stands today: it holds through the day after the last active one, and is over once a whole day has been missed.
    public static int currentAsOf(Streak streak, LocalDate today) {
        LocalDate last = streak.lastActiveDay();
        if (last == null || last.isBefore(today.minusDays(1))) {
            return 0;
        }
        return streak.current();
    }

}
