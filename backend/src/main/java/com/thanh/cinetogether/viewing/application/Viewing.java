package com.thanh.cinetogether.viewing.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.thanh.cinetogether.viewing.domain.StreakRules;
import com.thanh.cinetogether.viewing.domain.StreakRules.Streak;
import com.thanh.cinetogether.viewing.domain.ViewingInput;
import com.thanh.cinetogether.viewing.domain.WatchTimeRules;
import com.thanh.cinetogether.viewing.persistence.StoredStats;
import com.thanh.cinetogether.viewing.persistence.ViewingRows;

/**
 * What users watch (FR-MOV-07 and FR-MOV-08): the beats of the players become watch time, days, streaks and views. Every operation is of one
 * user, who is always the caller. The "day" is a day of the zone of the service ({@code app.viewing.zone}), not of UTC, so a streak does not
 * end in the middle of the morning of the people who watch.
 */
@Service
public class Viewing {

    private final ViewingRows rows;
    private final ZoneId zone;

    Viewing(ViewingRows rows, @Value("${app.viewing.zone:Asia/Ho_Chi_Minh}") String zone) {
        this.rows = rows;
        this.zone = ZoneId.of(zone);
    }

    // One short transaction that holds the row of the user until it ends: the beats of one user are worked out one after the other.
    @Transactional
    public void record(UUID userId, ViewingInput input, Instant now) {
        StoredStats stats = rows.lockStats(userId);
        LocalDate today = now.atZone(zone).toLocalDate();

        int credit = WatchTimeRules.credit(input.seconds(), stats.lastHeartbeatAt(), now);
        int before = rows.secondsOn(userId, today);
        int added = WatchTimeRules.withinTheDay(before, credit);

        Streak streak = new Streak(stats.currentStreak(), stats.longestStreak(), stats.lastActiveDay());
        if (added > 0) {
            rows.addToDay(userId, today, added);
            // The streak grows at the moment the day first holds a minute, and only then: that moment can happen once a day, and the lock
            // above keeps two beats from both seeing it.
            if (StreakRules.becomesActive(before, before + added)) {
                streak = StreakRules.onActiveDay(streak, today);
            }
        }
        // A beat that came late must not move the moment of the last beat back.
        Instant lastBeat = stats.lastHeartbeatAt() != null && stats.lastHeartbeatAt().isAfter(now) ? stats.lastHeartbeatAt() : now;
        rows.saveStats(userId, new StoredStats(stats.totalSeconds() + added, streak.current(), streak.longest(), streak.lastActiveDay(), lastBeat));

        if (input.countsAsView()) {
            rows.upsertView(userId, input, now);
        }
    }

    // The stored streak only changes when the user watches, so the current one is worked out as of today.
    @Transactional(readOnly = true)
    public WatchStats stats(UUID userId, Instant now) {
        return rows.findStats(userId)
                .map(stored -> new WatchStats(stored.totalSeconds(),
                        StreakRules.currentAsOf(new Streak(stored.currentStreak(), stored.longestStreak(), stored.lastActiveDay()),
                                now.atZone(zone).toLocalDate()),
                        stored.longestStreak(), stored.lastActiveDay()))
                .orElse(new WatchStats(0, 0, 0, null));
    }

    // The movies seen by most people; everybody may ask, and what comes back says nothing about who watched.
    @Transactional(readOnly = true)
    public List<TrendingMovie> trending(int limit) {
        return rows.trending(limit).stream()
                .map(row -> new TrendingMovie(row.providerKey(), row.movieId(), row.title(), row.originalTitle(), row.posterUrl(), row.releaseYear(), row.type(), row.viewers()))
                .toList();
    }

}
