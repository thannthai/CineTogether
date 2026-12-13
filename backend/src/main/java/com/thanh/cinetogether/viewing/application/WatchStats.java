package com.thanh.cinetogether.viewing.application;

import java.time.LocalDate;

/** What is known about a user's watching: all the time, the streak as it stands today, the longest streak, and the last day that counted. */
public record WatchStats(long totalSeconds, int currentStreak, int longestStreak, LocalDate lastActiveDay) {
}
