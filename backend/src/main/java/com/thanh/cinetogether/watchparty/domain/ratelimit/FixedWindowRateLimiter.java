package com.thanh.cinetogether.watchparty.domain.ratelimit;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lets each client make up to {@code maxRequests} requests in a window that starts at the client's first request; the next ones are
 * refused until that window is over, then the client counts afresh. It lives in memory, so it is right for a single instance only
 * (decision D3 in watch-party-plan.md); with several instances the counts would have to be shared, or the limit set in front of them.
 * <p>
 * Known weakness of a fixed window: a client can use the end of one window and the start of the next together, so twice the limit
 * for a moment. That is fine for a light read-only endpoint.
 */
public final class FixedWindowRateLimiter {

    /** The answer for one request: allowed, or refused with the whole seconds to wait (at least one). */
    public record Decision(boolean allowed, long retryAfterSeconds) {

        private static final Decision ALLOWED = new Decision(true, 0);

    }

    private record Window(Instant start, int count) {
    }

    private final int maxRequests;
    private final Duration window;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> nextCleanup = new AtomicReference<>(Instant.EPOCH);

    public FixedWindowRateLimiter(int maxRequests, Duration window) {
        if (maxRequests < 1) {
            throw new IllegalArgumentException("maxRequests must be at least 1.");
        }
        if (window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window must be positive.");
        }
        this.maxRequests = maxRequests;
        this.window = window;
    }

    // The time is a parameter, so a test can walk through windows without waiting.
    public Decision check(String clientKey, Instant now) {
        forgetQuietClientsIfDue(now);
        Decision[] decision = new Decision[1];
        // compute() runs for one key at a time, so two requests of one client at the same moment are counted one after the other.
        windows.compute(clientKey, (key, current) -> {
            if (current == null || !now.isBefore(current.start().plus(window))) {
                decision[0] = Decision.ALLOWED;
                return new Window(now, 1);
            }
            if (current.count() < maxRequests) {
                decision[0] = Decision.ALLOWED;
                return new Window(current.start(), current.count() + 1);
            }
            // Refused: the window is left as it is, so trying again and again does not push its end away.
            decision[0] = new Decision(false, secondsUntil(current.start().plus(window), now));
            return current;
        });
        return decision[0];
    }

    // At most once a window, drop the clients whose window is over, so the memory does not grow with every address ever seen.
    private void forgetQuietClientsIfDue(Instant now) {
        Instant due = nextCleanup.get();
        if (now.isBefore(due)) {
            return;
        }
        if (nextCleanup.compareAndSet(due, now.plus(window))) {
            windows.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().start().plus(window)));
        }
    }

    private static long secondsUntil(Instant end, Instant now) {
        long millis = Duration.between(now, end).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }

    // For the tests: how many clients are being remembered.
    int trackedClients() {
        return windows.size();
    }

}
