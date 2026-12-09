package com.thanh.cinetogether.watchparty.domain.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

// A fixed window per client: up to N requests in a window that starts at the client's first request; the next ones are refused until
// the window is over. In memory, so right for one instance only (decision D3 in watch-party-plan.md).
class FixedWindowRateLimiterTests {

    private static final Instant T0 = Instant.parse("2026-12-09T10:00:00Z");

    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(3, Duration.ofMinutes(1));

    @Test
    void upToTheLimitIsAllowedAndTheNextRequestIsRefused() {
        assertThat(limiter.check("a", T0).allowed()).isTrue();
        assertThat(limiter.check("a", T0.plusSeconds(1)).allowed()).isTrue();
        assertThat(limiter.check("a", T0.plusSeconds(2)).allowed()).isTrue();

        assertThat(limiter.check("a", T0.plusSeconds(3)).allowed()).isFalse();
    }

    // The refusal says how long to wait: until the window ends, rounded up to a whole second, and never less than one.
    @Test
    void aRefusalSaysHowLongToWait() {
        limiter.check("a", T0);
        limiter.check("a", T0);
        limiter.check("a", T0);

        assertThat(limiter.check("a", T0.plusSeconds(20)).retryAfterSeconds()).isEqualTo(40);
        assertThat(limiter.check("a", T0.plusMillis(59_500)).retryAfterSeconds()).isEqualTo(1);
        assertThat(limiter.check("a", T0.plusMillis(59_999)).retryAfterSeconds()).isEqualTo(1);
    }

    // The window is over exactly one window after it started: from then on the client counts afresh.
    @Test
    void whenTheWindowIsOverTheClientStartsAgain() {
        limiter.check("a", T0);
        limiter.check("a", T0);
        limiter.check("a", T0);
        assertThat(limiter.check("a", T0.plusSeconds(59)).allowed()).isFalse();

        assertThat(limiter.check("a", T0.plusSeconds(60)).allowed()).isTrue();
        assertThat(limiter.check("a", T0.plusSeconds(61)).allowed()).isTrue();
        assertThat(limiter.check("a", T0.plusSeconds(62)).allowed()).isTrue();
        assertThat(limiter.check("a", T0.plusSeconds(63)).allowed()).isFalse();
    }

    // Refused requests do not push the end of the window away, or a client that keeps trying would never get in again.
    @Test
    void refusedRequestsDoNotExtendTheWindow() {
        limiter.check("a", T0);
        limiter.check("a", T0);
        limiter.check("a", T0);
        for (int second = 1; second < 60; second++) {
            limiter.check("a", T0.plusSeconds(second));
        }

        assertThat(limiter.check("a", T0.plusSeconds(60)).allowed()).isTrue();
    }

    @Test
    void eachClientHasItsOwnCount() {
        limiter.check("a", T0);
        limiter.check("a", T0);
        limiter.check("a", T0);

        assertThat(limiter.check("a", T0).allowed()).isFalse();
        assertThat(limiter.check("b", T0).allowed()).isTrue();
    }

    // Clients that went quiet are forgotten, so the memory does not grow with every address ever seen.
    @Test
    void clientsWhoseWindowIsOverAreForgotten() {
        limiter.check("a", T0);
        limiter.check("b", T0.plusSeconds(10));
        assertThat(limiter.trackedClients()).isEqualTo(2);

        limiter.check("c", T0.plusSeconds(200));

        assertThat(limiter.trackedClients()).isEqualTo(1);
    }

    @Test
    void theSettingsMustMakeSense() {
        assertThatThrownBy(() -> new FixedWindowRateLimiter(0, Duration.ofMinutes(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FixedWindowRateLimiter(5, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FixedWindowRateLimiter(5, Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
    }

}
