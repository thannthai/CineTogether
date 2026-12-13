package com.thanh.cinetogether.watchprogress.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.Concurrently;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchprogress.domain.ProgressInput;

// The rows of continue watching on a real PostgreSQL: one row per user and movie, newest first, only the owner's, at most 50 per user.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ProgressRowsTests {

    private static final long MINUTE = 60_000;
    private static final Instant T0 = Instant.parse("2026-12-13T10:00:00Z");

    @Autowired
    private ProgressRows rows;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private UUID user() {
        return new RoomFixtures(jdbc).user("Viewer");
    }

    private static ProgressInput input(String movie, String episode, long position) {
        return ProgressInput.validated("kkphim", movie, episode, position, 25 * MINUTE, "Phim " + movie, "Movie " + movie,
                "https://img.example/" + movie + ".jpg", "Tập " + episode);
    }

    @Test
    void savingCreatesTheRowAndTellsItBack() {
        UUID user = user();

        rows.upsert(user, input("ao-ashi", "2", 3 * MINUTE), T0);

        Optional<SavedProgress> saved = rows.find(user, "kkphim", "ao-ashi");
        assertThat(saved).isPresent();
        assertThat(saved.get().episodeId()).isEqualTo("2");
        assertThat(saved.get().episodeTitle()).isEqualTo("Tập 2");
        assertThat(saved.get().positionMs()).isEqualTo(3 * MINUTE);
        assertThat(saved.get().durationMs()).isEqualTo(25 * MINUTE);
        assertThat(saved.get().title()).isEqualTo("Phim ao-ashi");
        assertThat(saved.get().originalTitle()).isEqualTo("Movie ao-ashi");
        assertThat(saved.get().posterUrl()).isEqualTo("https://img.example/ao-ashi.jpg");
        assertThat(saved.get().updatedAt()).isEqualTo(T0);
    }

    // One row per movie: another episode, or a later position, replaces what was there.
    @Test
    void savingTheSameMovieAgainReplacesTheRow() {
        UUID user = user();
        rows.upsert(user, input("ao-ashi", "2", 3 * MINUTE), T0);

        rows.upsert(user, input("ao-ashi", "3", 8 * MINUTE), T0.plusSeconds(60));

        assertThat(rows.list(user, 10)).hasSize(1);
        SavedProgress saved = rows.find(user, "kkphim", "ao-ashi").orElseThrow();
        assertThat(saved.episodeId()).isEqualTo("3");
        assertThat(saved.positionMs()).isEqualTo(8 * MINUTE);
        assertThat(saved.updatedAt()).isEqualTo(T0.plusSeconds(60));
    }

    @Test
    void theListIsNewestFirstAndLimited() {
        UUID user = user();
        rows.upsert(user, input("a", "1", MINUTE), T0);
        rows.upsert(user, input("b", "1", MINUTE), T0.plusSeconds(10));
        rows.upsert(user, input("c", "1", MINUTE), T0.plusSeconds(20));

        assertThat(rows.list(user, 10)).extracting(SavedProgress::movieId).containsExactly("c", "b", "a");
        assertThat(rows.list(user, 2)).extracting(SavedProgress::movieId).containsExactly("c", "b");
    }

    // What one user watched is nobody else's business: every read and every delete is of the caller's own rows.
    @Test
    void usersDoNotSeeOrTouchEachOthersRows() {
        UUID alone = user();
        UUID other = user();
        rows.upsert(alone, input("secret-movie", "1", MINUTE), T0);

        assertThat(rows.list(other, 10)).isEmpty();
        assertThat(rows.find(other, "kkphim", "secret-movie")).isEmpty();
        assertThat(rows.delete(other, "kkphim", "secret-movie")).isFalse();
        assertThat(rows.find(alone, "kkphim", "secret-movie")).isPresent();
    }

    @Test
    void deletingRemovesTheRowAndAnotherDeleteFindsNothing() {
        UUID user = user();
        rows.upsert(user, input("a", "1", MINUTE), T0);
        rows.upsert(user, input("b", "1", MINUTE), T0);

        assertThat(rows.delete(user, "kkphim", "a")).isTrue();
        assertThat(rows.delete(user, "kkphim", "a")).isFalse();

        assertThat(rows.list(user, 10)).extracting(SavedProgress::movieId).containsExactly("b");
    }

    @Test
    void onlyTheFiftyNewestMoviesOfAUserAreKept() {
        UUID user = user();
        UUID bystander = user();
        rows.upsert(bystander, input("old-but-not-mine", "1", MINUTE), T0.minusSeconds(3600));
        for (int i = 0; i < 55; i++) {
            rows.upsert(user, input("movie-" + i, "1", MINUTE), T0.plusSeconds(i));
        }

        List<SavedProgress> kept = rows.list(user, 100);

        assertThat(kept).hasSize(50);
        assertThat(kept.get(0).movieId()).isEqualTo("movie-54");
        assertThat(kept.get(49).movieId()).isEqualTo("movie-5");
        // Another user's rows are never pruned for this user's sake.
        assertThat(rows.list(bystander, 10)).hasSize(1);
    }

    // The same movie saved by many requests at once (the timer and the closing of the page, two devices): one row, and no request fails.
    @Test
    void manySavesOfTheSameMovieAtOnceLeaveOneRowAndFailNone() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID user = user();
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                long position = (i + 1) * MINUTE;
                tasks.add(() -> {
                    rows.upsert(user, input("same", "1", position), T0);
                    return "saved";
                });
            }

            List<Object> results = Concurrently.runAllAtOnce(tasks);

            assertThat(results).containsOnly("saved");
            assertThat(rows.list(user, 10)).hasSize(1);
        }
    }

    // The table refuses what the application never sends, as a last defence.
    @Test
    void theTableRefusesAPositionPastTheEnd() {
        UUID user = user();

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO watch_progress (user_id, provider_key, movie_external_id, episode_external_id, position_ms, "
                + "duration_ms, title, updated_at) VALUES (:u, 'p', 'm', 'e', 2000, 1000, 'T', now())").param("u", user).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theRowsOfAUserGoWithTheUser() {
        UUID user = user();
        rows.upsert(user, input("a", "1", MINUTE), T0);

        jdbc.sql("DELETE FROM app_users WHERE id = :id").param("id", user).update();

        assertThat(rows.find(user, "kkphim", "a")).isEmpty();
    }

}
