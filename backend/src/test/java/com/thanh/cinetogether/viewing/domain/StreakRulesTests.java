package com.thanh.cinetogether.viewing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

// The streak of days on which a user watched (FR-MOV-08): a day counts once it holds a minute of watching.
class StreakRulesTests {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

    private static StreakRules.Streak streak(int current, int longest, LocalDate lastActive) {
        return new StreakRules.Streak(current, longest, lastActive);
    }

    // ---- when a day starts to count ----

    @Test
    void aDayBecomesActiveWhenItCrossesAMinuteForTheFirstTime() {
        assertThat(StreakRules.becomesActive(0, 59)).isFalse();
        assertThat(StreakRules.becomesActive(0, 60)).isTrue();
        assertThat(StreakRules.becomesActive(59, 65)).isTrue();
        assertThat(StreakRules.becomesActive(60, 90)).isFalse();
        assertThat(StreakRules.becomesActive(120, 150)).isFalse();
    }

    // ---- the first day, the next day, a gap ----

    @Test
    void theFirstActiveDayStartsAStreakOfOne() {
        assertThat(StreakRules.onActiveDay(streak(0, 0, null), TODAY)).isEqualTo(streak(1, 1, TODAY));
    }

    @Test
    void theDayAfterAnActiveDayExtendsTheStreak() {
        assertThat(StreakRules.onActiveDay(streak(3, 5, TODAY.minusDays(1)), TODAY)).isEqualTo(streak(4, 5, TODAY));
    }

    @Test
    void theLongestStreakFollowsTheCurrentOneWhenItIsPassed() {
        assertThat(StreakRules.onActiveDay(streak(5, 5, TODAY.minusDays(1)), TODAY)).isEqualTo(streak(6, 6, TODAY));
    }

    @Test
    void aMissedDayStartsANewStreakAndKeepsTheLongest() {
        assertThat(StreakRules.onActiveDay(streak(7, 9, TODAY.minusDays(2)), TODAY)).isEqualTo(streak(1, 9, TODAY));
        assertThat(StreakRules.onActiveDay(streak(2, 2, TODAY.minusDays(30)), TODAY)).isEqualTo(streak(1, 2, TODAY));
    }

    @Test
    void theSameDayCountedAgainChangesNothing() {
        assertThat(StreakRules.onActiveDay(streak(3, 5, TODAY), TODAY)).isEqualTo(streak(3, 5, TODAY));
    }

    // A last active day after today (the clock moved back, or the zone changed) is left alone instead of being broken.
    @Test
    void aLastActiveDayInTheFutureChangesNothing() {
        assertThat(StreakRules.onActiveDay(streak(3, 5, TODAY.plusDays(1)), TODAY)).isEqualTo(streak(3, 5, TODAY.plusDays(1)));
    }

    // ---- what the current streak is, today ----

    @Test
    void theCurrentStreakHoldsUntilADayIsMissed() {
        assertThat(StreakRules.currentAsOf(streak(4, 6, TODAY), TODAY)).isEqualTo(4);
        assertThat(StreakRules.currentAsOf(streak(4, 6, TODAY.minusDays(1)), TODAY)).isEqualTo(4);
    }

    @Test
    void theCurrentStreakIsOverOnceADayHasBeenMissed() {
        assertThat(StreakRules.currentAsOf(streak(4, 6, TODAY.minusDays(2)), TODAY)).isZero();
        assertThat(StreakRules.currentAsOf(streak(0, 0, null), TODAY)).isZero();
    }

}
