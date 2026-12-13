package com.thanh.cinetogether.watchprogress.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.thanh.cinetogether.watchprogress.domain.ProgressInput;

/** The rows of {@code watch_progress}. Every statement names the user, so a user can only reach their own rows. */
@Component
public class ProgressRows {

    // Movies kept per user; the oldest go first.
    public static final int KEEP = 50;

    private static final String COLUMNS = "provider_key, movie_external_id, episode_external_id, episode_title, position_ms, duration_ms, "
            + "title, original_title, poster_url, updated_at";

    private final JdbcClient jdbc;

    ProgressRows(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // One atomic statement: the timer, the closing of the page and a second device may all save the same movie at once, and the last one
    // wins without anybody failing (a check-then-insert would break on the primary key).
    @Transactional
    public void upsert(UUID userId, ProgressInput input, Instant now) {
        jdbc.sql("""
                        INSERT INTO watch_progress (user_id, provider_key, movie_external_id, episode_external_id, position_ms, duration_ms,
                                                    title, original_title, poster_url, episode_title, updated_at)
                        VALUES (:user, :provider, :movie, :episode, :position, :duration, :title, :originalTitle, :poster, :episodeTitle, :now)
                        ON CONFLICT (user_id, provider_key, movie_external_id) DO UPDATE SET
                            episode_external_id = EXCLUDED.episode_external_id,
                            position_ms = EXCLUDED.position_ms,
                            duration_ms = EXCLUDED.duration_ms,
                            title = EXCLUDED.title,
                            original_title = EXCLUDED.original_title,
                            poster_url = EXCLUDED.poster_url,
                            episode_title = EXCLUDED.episode_title,
                            updated_at = EXCLUDED.updated_at
                        """)
                .param("user", userId)
                .param("provider", input.providerKey())
                .param("movie", input.movieId())
                .param("episode", input.episodeId())
                .param("position", input.positionMs())
                .param("duration", input.durationMs())
                .param("title", input.title())
                .param("originalTitle", input.originalTitle())
                .param("poster", input.posterUrl())
                .param("episodeTitle", input.episodeTitle())
                .param("now", OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .update();
        prune(userId);
    }

    // Only this user's rows: the ones beyond the newest KEEP go.
    private void prune(UUID userId) {
        jdbc.sql("""
                        DELETE FROM watch_progress
                        WHERE user_id = :user
                          AND (provider_key, movie_external_id) NOT IN (
                              SELECT provider_key, movie_external_id FROM watch_progress
                              WHERE user_id = :user
                              ORDER BY updated_at DESC, provider_key, movie_external_id
                              LIMIT :keep)
                        """)
                .param("user", userId)
                .param("keep", KEEP)
                .update();
    }

    @Transactional
    public boolean delete(UUID userId, String providerKey, String movieId) {
        return jdbc.sql("DELETE FROM watch_progress WHERE user_id = :user AND provider_key = :provider AND movie_external_id = :movie")
                .param("user", userId).param("provider", providerKey).param("movie", movieId).update() > 0;
    }

    @Transactional(readOnly = true)
    public Optional<SavedProgress> find(UUID userId, String providerKey, String movieId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM watch_progress WHERE user_id = :user AND provider_key = :provider AND movie_external_id = :movie")
                .param("user", userId).param("provider", providerKey).param("movie", movieId)
                .query((rs, row) -> map(rs)).optional();
    }

    // Most recently watched first.
    @Transactional(readOnly = true)
    public List<SavedProgress> list(UUID userId, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM watch_progress WHERE user_id = :user "
                        + "ORDER BY updated_at DESC, provider_key, movie_external_id LIMIT :limit")
                .param("user", userId).param("limit", limit)
                .query((rs, row) -> map(rs)).list();
    }

    private static SavedProgress map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SavedProgress(rs.getString("provider_key"), rs.getString("movie_external_id"), rs.getString("episode_external_id"),
                rs.getString("episode_title"), rs.getLong("position_ms"), rs.getLong("duration_ms"), rs.getString("title"),
                rs.getString("original_title"), rs.getString("poster_url"), rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

}
