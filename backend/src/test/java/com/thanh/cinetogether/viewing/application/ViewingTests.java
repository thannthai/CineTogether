package com.thanh.cinetogether.viewing.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.viewing.domain.ViewingInput;
import com.thanh.cinetogether.watchparty.Concurrently;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// What the beats of the players add up to (FR-MOV-07 and FR-MOV-08): time, days, streaks and views, on a real PostgreSQL. The day is a day of
// Vietnam (UTC+7), so 17:00 UTC is midnight.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ViewingTests {

    // Midday in Vietnam on 2026-12-13.
    private static final Instant NOON = Instant.parse("2026-12-13T05:00:00Z");

    @Autowired
    private Viewing viewing;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private UUID user() {
        return new RoomFixtures(jdbc).user("Viewer");
    }

    private static ViewingInput beat(String movie, int seconds, int sessionSeconds) {
        return ViewingInput.validated("kkphim", movie, "Phim " + movie, "Movie " + movie, "https://img.example/" + movie + ".jpg", 2019, "SERIES",
                seconds, sessionSeconds);
    }

    // A minute of real watching on a day, in two beats of thirty seconds that are thirty seconds apart.
    private void watchAMinute(UUID user, Instant start) {
        viewing.record(user, beat("m", 30, 30), start);
        viewing.record(user, beat("m", 30, 60), start.plusSeconds(30));
    }

    private int daySeconds(UUID user, String day) {
        return jdbc.sql("SELECT seconds FROM user_watch_days WHERE user_id = :u AND day = CAST(:d AS date)").param("u", user).param("d", day)
                .query(Integer.class).optional().orElse(0);
    }

    private int viewRows(UUID user) {
        return jdbc.sql("SELECT count(*) FROM movie_views WHERE user_id = :u").param("u", user).query(Integer.class).single();
    }

    // ---- time ----

    @Test
    void aBeatIsAddedToTheDayAndToTheTotal() {
        UUID user = user();

        viewing.record(user, beat("m", 10, 10), NOON);

        assertThat(daySeconds(user, "2026-12-13")).isEqualTo(10);
        assertThat(viewing.stats(user, NOON).totalSeconds()).isEqualTo(10);
    }

    @Test
    void timeIsNotCreditedFasterThanItPasses() {
        UUID user = user();

        viewing.record(user, beat("m", 30, 30), NOON);
        viewing.record(user, beat("m", 30, 60), NOON);

        // The first beat gets its thirty seconds; the second came at the same moment and gets only the tolerance.
        assertThat(viewing.stats(user, NOON).totalSeconds()).isEqualTo(32);
    }

    @Test
    void aDayHoldsAtMostTwentyFourHours() {
        UUID user = user();
        viewing.record(user, beat("m", 1, 1), NOON.minusSeconds(100));
        jdbc.sql("UPDATE user_watch_days SET seconds = 86390 WHERE user_id = :u").param("u", user).update();

        viewing.record(user, beat("m", 30, 30), NOON);

        assertThat(daySeconds(user, "2026-12-13")).isEqualTo(86_400);
    }

    // ---- days and streaks ----

    @Test
    void aDayWithLessThanAMinuteDoesNotCount() {
        UUID user = user();

        viewing.record(user, beat("m", 30, 30), NOON);

        assertThat(viewing.stats(user, NOON).currentStreak()).isZero();
        assertThat(viewing.stats(user, NOON).lastActiveDay()).isNull();
    }

    @Test
    void theFirstMinuteOfADayStartsTheStreakAndMoreMinutesDoNotAddToIt() {
        UUID user = user();

        watchAMinute(user, NOON);
        viewing.record(user, beat("m", 30, 90), NOON.plusSeconds(60));
        viewing.record(user, beat("m", 30, 120), NOON.plusSeconds(90));

        WatchStats stats = viewing.stats(user, NOON);
        assertThat(stats.currentStreak()).isEqualTo(1);
        assertThat(stats.longestStreak()).isEqualTo(1);
        assertThat(stats.lastActiveDay()).isEqualTo(LocalDate.of(2026, 12, 13));
    }

    @Test
    void daysInARowMakeAStreakAndAMissedDayEndsIt() {
        UUID user = user();
        watchAMinute(user, NOON);
        watchAMinute(user, NOON.plusSeconds(86_400));
        watchAMinute(user, NOON.plusSeconds(2 * 86_400));
        assertThat(viewing.stats(user, NOON.plusSeconds(2 * 86_400)).currentStreak()).isEqualTo(3);

        // Two days are missed; the next one starts again, and the longest is kept.
        watchAMinute(user, NOON.plusSeconds(5 * 86_400));

        WatchStats stats = viewing.stats(user, NOON.plusSeconds(5 * 86_400));
        assertThat(stats.currentStreak()).isEqualTo(1);
        assertThat(stats.longestStreak()).isEqualTo(3);
    }

    // The stored streak only changes when the user watches, so the answer works out what it is today.
    @Test
    void theCurrentStreakIsOverOnceADayIsMissedEvenIfNothingWasWatched() {
        UUID user = user();
        watchAMinute(user, NOON);
        watchAMinute(user, NOON.plusSeconds(86_400));

        assertThat(viewing.stats(user, NOON.plusSeconds(86_400)).currentStreak()).isEqualTo(2);
        assertThat(viewing.stats(user, NOON.plusSeconds(2 * 86_400)).currentStreak()).isEqualTo(2);
        WatchStats later = viewing.stats(user, NOON.plusSeconds(3 * 86_400));
        assertThat(later.currentStreak()).isZero();
        assertThat(later.longestStreak()).isEqualTo(2);
    }

    // 16:59 UTC is 23:59 in Vietnam and 17:01 UTC is 00:01 the next day: the same day in UTC, two days for the people who watch.
    @Test
    void theDayIsADayOfVietnamAndNotOfUtc() {
        UUID user = user();
        watchAMinute(user, Instant.parse("2026-12-13T16:57:00Z"));
        watchAMinute(user, Instant.parse("2026-12-13T17:01:00Z"));

        WatchStats stats = viewing.stats(user, Instant.parse("2026-12-13T17:05:00Z"));

        assertThat(stats.currentStreak()).isEqualTo(2);
        assertThat(stats.lastActiveDay()).isEqualTo(LocalDate.of(2026, 12, 14));
    }

    @Test
    void aUserWhoNeverWatchedHasEmptyStats() {
        WatchStats stats = viewing.stats(user(), NOON);

        assertThat(stats).isEqualTo(new WatchStats(0, 0, 0, null));
    }

    // ---- who has seen a movie ----

    @Test
    void aMovieIsSeenAfterThirtySecondsOfPlayAndOnlyOnceBySomebody() {
        UUID user = user();

        viewing.record(user, beat("m", 10, 29), NOON);
        assertThat(viewRows(user)).isZero();

        viewing.record(user, beat("m", 10, 30), NOON.plusSeconds(10));
        viewing.record(user, beat("m", 10, 40), NOON.plusSeconds(20));
        viewing.record(user, beat("m", 10, 10), NOON.plusSeconds(86_400));

        assertThat(viewRows(user)).isEqualTo(1);
    }

    @Test
    void aViewKeepsTheFirstMomentAndFollowsTheLastOne() {
        UUID user = user();
        viewing.record(user, beat("m", 10, 30), NOON);

        viewing.record(user, beat("m", 10, 30), NOON.plusSeconds(86_400));

        assertThat(jdbc.sql("SELECT first_viewed_at = :first AND last_viewed_at = :last FROM movie_views WHERE user_id = :u")
                .param("first", java.time.OffsetDateTime.ofInstant(NOON, java.time.ZoneOffset.UTC))
                .param("last", java.time.OffsetDateTime.ofInstant(NOON.plusSeconds(86_400), java.time.ZoneOffset.UTC)).param("u", user)
                .query(Boolean.class).single()).isTrue();
    }

    // ---- the beats of one user at the same moment ----

    @Test
    void manyBeatsAtOnceAreAllAddedUp() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID user = user();
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                int at = i;
                tasks.add(() -> {
                    viewing.record(user, beat("m", 1, 1), NOON.plusSeconds(at));
                    return "done";
                });
            }

            List<Object> results = Concurrently.runAllAtOnce(tasks);

            assertThat(results).containsOnly("done");
            assertThat(viewing.stats(user, NOON).totalSeconds()).isEqualTo(12);
            assertThat(daySeconds(user, "2026-12-13")).isEqualTo(12);
        }
    }

    // Two beats that both come after the day had 59 seconds: only one of them takes the day over the minute, and the streak grows once.
    @Test
    void theMomentADayBecomesActiveIsCountedOnceWhateverTheOrder() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID user = user();
            viewing.record(user, beat("m", 1, 1), NOON.minusSeconds(1000));
            jdbc.sql("UPDATE user_watch_days SET seconds = 59 WHERE user_id = :u").param("u", user).update();
            jdbc.sql("UPDATE user_watch_stats SET current_streak = 3, longest_streak = 3, last_active_day = DATE '2026-12-12' WHERE user_id = :u")
                    .param("u", user).update();
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                int at = i;
                tasks.add(() -> {
                    viewing.record(user, beat("m", 5, 5), NOON.plusSeconds(10 * at));
                    return "done";
                });
            }

            Concurrently.runAllAtOnce(tasks);

            assertThat(viewing.stats(user, NOON).currentStreak()).isEqualTo(4);
        }
    }

    // ---- the most watched ----

    @Test
    void theMostWatchedAreTheMoviesSeenByMostPeople() {
        String tag = "t" + UUID.randomUUID().toString().substring(0, 8);
        UUID a = user();
        UUID b = user();
        UUID c = user();
        for (UUID user : List.of(a, b, c)) {
            viewing.record(user, beat(tag + "-big", 10, 30), NOON);
        }
        viewing.record(a, beat(tag + "-small", 10, 30), NOON);
        // The same person seeing the same movie again is still one person.
        viewing.record(a, beat(tag + "-big", 10, 30), NOON.plusSeconds(86_400));

        List<TrendingMovie> top = viewing.trending(200).stream().filter(movie -> movie.movieId().startsWith(tag)).toList();

        assertThat(top).extracting(TrendingMovie::movieId).containsExactly(tag + "-big", tag + "-small");
        assertThat(top).extracting(TrendingMovie::viewers).containsExactly(3L, 1L);
        assertThat(top.get(0).title()).isEqualTo("Phim " + tag + "-big");
        assertThat(top.get(0).posterUrl()).isEqualTo("https://img.example/" + tag + "-big.jpg");
        assertThat(top.get(0).releaseYear()).isEqualTo(2019);
        assertThat(top.get(0).type()).isEqualTo("SERIES");
    }

    @Test
    void movieWithTheSamePeopleAreOrderedByTheMostRecentView() {
        String tag = "t" + UUID.randomUUID().toString().substring(0, 8);
        UUID a = user();
        viewing.record(a, beat(tag + "-old", 10, 30), NOON);
        viewing.record(a, beat(tag + "-new", 10, 30), NOON.plusSeconds(3600));

        List<TrendingMovie> top = viewing.trending(200).stream().filter(movie -> movie.movieId().startsWith(tag)).toList();

        assertThat(top).extracting(TrendingMovie::movieId).containsExactly(tag + "-new", tag + "-old");
    }

    @Test
    void theListIsAsLongAsAskedAndAMovieNobodySawIsNotInIt() {
        UUID a = user();
        viewing.record(a, beat("seen-" + UUID.randomUUID(), 10, 30), NOON);
        viewing.record(a, beat("never-" + UUID.randomUUID(), 10, 29), NOON.plusSeconds(10));

        List<TrendingMovie> top = viewing.trending(1);

        assertThat(top).hasSize(1);
        assertThat(viewing.trending(200)).noneMatch(movie -> movie.movieId().startsWith("never-"));
    }

}
