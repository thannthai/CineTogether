package com.thanh.cinetogether.viewing.persistence;

import java.time.Instant;
import java.time.LocalDate;

/** The row of {@code user_watch_stats}: what is worked out in advance about one user. */
public record StoredStats(long totalSeconds, int currentStreak, int longestStreak, LocalDate lastActiveDay, Instant lastHeartbeatAt) {
}
