package com.thanh.cinetogether.viewing.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

// The time a user is credited with: what the player says it played, held to what is possible.
class WatchTimeRulesTests {

    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");

    @Test
    void aBeatIsCreditedAsReportedWhenTheTimeHasPassed() {
        assertThat(WatchTimeRules.credit(10, NOW.minusSeconds(10), NOW)).isEqualTo(10);
        assertThat(WatchTimeRules.credit(10, NOW.minusSeconds(3600), NOW)).isEqualTo(10);
    }

    @Test
    void theFirstBeatOfAUserIsCreditedAsReported() {
        assertThat(WatchTimeRules.credit(10, null, NOW)).isEqualTo(10);
    }

    @Test
    void aBeatIsAtMostThirtySeconds() {
        assertThat(WatchTimeRules.credit(30, null, NOW)).isEqualTo(30);
        assertThat(WatchTimeRules.credit(31, null, NOW)).isEqualTo(30);
        assertThat(WatchTimeRules.credit(100_000, NOW.minusSeconds(3600), NOW)).isEqualTo(30);
    }

    // Nobody plays more than the time that has gone by since the last beat (a little more is allowed: clocks and timers are not exact).
    @Test
    void timeCannotBeCreditedFasterThanItPasses() {
        assertThat(WatchTimeRules.credit(30, NOW.minusSeconds(1), NOW)).isEqualTo(3);
        assertThat(WatchTimeRules.credit(30, NOW.minusSeconds(10), NOW)).isEqualTo(12);
        assertThat(WatchTimeRules.credit(5, NOW.minusSeconds(10), NOW)).isEqualTo(5);
    }

    @Test
    void aBeatThatArrivesAtTheSameMomentOrEarlierGetsOnlyTheTolerance() {
        assertThat(WatchTimeRules.credit(30, NOW, NOW)).isEqualTo(2);
        assertThat(WatchTimeRules.credit(30, NOW.plusSeconds(5), NOW)).isEqualTo(2);
    }

    @Test
    void nothingIsCreditedForNothing() {
        assertThat(WatchTimeRules.credit(0, NOW.minusSeconds(10), NOW)).isZero();
        assertThat(WatchTimeRules.credit(-5, NOW.minusSeconds(10), NOW)).isZero();
    }

    @Test
    void aDayHoldsAtMostTwentyFourHours() {
        assertThat(WatchTimeRules.withinTheDay(86_390, 30)).isEqualTo(10);
        assertThat(WatchTimeRules.withinTheDay(86_400, 30)).isZero();
        assertThat(WatchTimeRules.withinTheDay(0, 30)).isEqualTo(30);
    }

}
