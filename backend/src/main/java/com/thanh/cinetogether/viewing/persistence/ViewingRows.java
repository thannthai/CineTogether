package com.thanh.cinetogether.viewing.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.thanh.cinetogether.viewing.domain.ViewingInput;

/** The rows of {@code movie_views}, {@code user_watch_days} and {@code user_watch_stats}. Every statement about a user names the user. */
@Component
public class ViewingRows {

    private final JdbcClient jdbc;

    ViewingRows(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // The row of the user is created if it is not there, and locked until the transaction ends: the beats of one user (two devices, the
    // timer and the closing of the page) are worked out one after the other, so the streak is never counted twice.
    @Transactional
    public StoredStats lockStats(UUID userId) {
        jdbc.sql("INSERT INTO user_watch_stats (user_id) VALUES (:user) ON CONFLICT (user_id) DO NOTHING").param("user", userId).update();
        return jdbc.sql("""
                        SELECT total_seconds, current_streak, longest_streak, last_active_day, last_heartbeat_at
                        FROM user_watch_stats WHERE user_id = :user FOR UPDATE
                        """).param("user", userId).query((rs, row) -> stats(rs)).single();
    }

    @Transactional(readOnly = true)
    public Optional<StoredStats> findStats(UUID userId) {
        return jdbc.sql("SELECT total_seconds, current_streak, longest_streak, last_active_day, last_heartbeat_at FROM user_watch_stats WHERE user_id = :user")
                .param("user", userId).query((rs, row) -> stats(rs)).optional();
    }

    @Transactional
    public void saveStats(UUID userId, StoredStats stats) {
        jdbc.sql("""
                        UPDATE user_watch_stats SET total_seconds = :total, current_streak = :current, longest_streak = :longest,
                                                    last_active_day = :lastDay, last_heartbeat_at = :beat
                        WHERE user_id = :user
                        """)
                .param("user", userId).param("total", stats.totalSeconds()).param("current", stats.currentStreak())
                .param("longest", stats.longestStreak()).param("lastDay", stats.lastActiveDay())
                .param("beat", stats.lastHeartbeatAt() == null ? null : OffsetDateTime.ofInstant(stats.lastHeartbeatAt(), ZoneOffset.UTC)).update();
    }

    @Transactional(readOnly = true)
    public int secondsOn(UUID userId, LocalDate day) {
        return jdbc.sql("SELECT seconds FROM user_watch_days WHERE user_id = :user AND day = :day").param("user", userId).param("day", day)
                .query(Integer.class).optional().orElse(0);
    }

    // The seconds are added to the day, and the day never holds more than it can (the check of the table is the last defence).
    @Transactional
    public void addToDay(UUID userId, LocalDate day, int seconds) {
        jdbc.sql("""
                        INSERT INTO user_watch_days (user_id, day, seconds) VALUES (:user, :day, LEAST(:seconds, 86400))
                        ON CONFLICT (user_id, day) DO UPDATE SET seconds = LEAST(86400, user_watch_days.seconds + EXCLUDED.seconds)
                        """).param("user", userId).param("day", day).param("seconds", seconds).update();
    }

    // The user has seen the movie: the first moment is kept, and the last one, the title and the poster follow the latest viewing.
    @Transactional
    public void upsertView(UUID userId, ViewingInput input, Instant now) {
        jdbc.sql("""
                        INSERT INTO movie_views (user_id, provider_key, movie_external_id, first_viewed_at, last_viewed_at, title, original_title, poster_url,
                                                 release_year, movie_type)
                        VALUES (:user, :provider, :movie, :now, :now, :title, :originalTitle, :poster, :year, :type)
                        ON CONFLICT (user_id, provider_key, movie_external_id) DO UPDATE SET
                            last_viewed_at = GREATEST(movie_views.last_viewed_at, EXCLUDED.last_viewed_at),
                            first_viewed_at = LEAST(movie_views.first_viewed_at, EXCLUDED.first_viewed_at),
                            title = EXCLUDED.title, original_title = EXCLUDED.original_title, poster_url = EXCLUDED.poster_url,
                            release_year = EXCLUDED.release_year, movie_type = EXCLUDED.movie_type
                        """)
                .param("user", userId).param("provider", input.providerKey()).param("movie", input.movieId())
                .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC)).param("title", input.title())
                .param("originalTitle", input.originalTitle()).param("poster", input.posterUrl()).param("year", input.releaseYear())
                .param("type", input.type()).update();
    }

    // The movies seen by most people, then the one seen most recently. Only the count of people comes out, never who they are.
    @Transactional(readOnly = true)
    public List<TrendingRow> trending(int limit) {
        return jdbc.sql("""
                        WITH top AS (
                            SELECT provider_key, movie_external_id, count(*) AS viewers, max(last_viewed_at) AS last_at
                            FROM movie_views
                            GROUP BY provider_key, movie_external_id
                            ORDER BY viewers DESC, last_at DESC, provider_key, movie_external_id
                            LIMIT :limit)
                        SELECT t.provider_key, t.movie_external_id, t.viewers, v.title, v.original_title, v.poster_url, v.release_year, v.movie_type
                        FROM top t
                        JOIN LATERAL (SELECT title, original_title, poster_url, release_year, movie_type FROM movie_views m
                                      WHERE m.provider_key = t.provider_key AND m.movie_external_id = t.movie_external_id
                                      ORDER BY m.last_viewed_at DESC LIMIT 1) v ON true
                        ORDER BY t.viewers DESC, t.last_at DESC, t.provider_key, t.movie_external_id
                        """)
                .param("limit", limit)
                .query((rs, row) -> new TrendingRow(rs.getString("provider_key"), rs.getString("movie_external_id"), rs.getString("title"),
                        rs.getString("original_title"), rs.getString("poster_url"), (Integer) rs.getObject("release_year"), rs.getString("movie_type"),
                        rs.getLong("viewers")))
                .list();
    }

    private static StoredStats stats(ResultSet rs) throws SQLException {
        java.sql.Date lastDay = rs.getDate("last_active_day");
        OffsetDateTime beat = rs.getObject("last_heartbeat_at", OffsetDateTime.class);
        return new StoredStats(rs.getLong("total_seconds"), rs.getInt("current_streak"), rs.getInt("longest_streak"),
                lastDay == null ? null : lastDay.toLocalDate(), beat == null ? null : beat.toInstant());
    }

}
