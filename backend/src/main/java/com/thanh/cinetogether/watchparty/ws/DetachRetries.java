package com.thanh.cinetogether.watchparty.ws;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.thanh.cinetogether.watchparty.application.Rooms;

/**
 * Keeps trying to release a member whose socket closed at a moment the database failed. Without it the member would stay CONNECTED, which nothing
 * else would ever undo (the sweeper looks at reservations, not at CONNECTED rows): a Host could not be replaced and the room would run for hours
 * with nobody at the remote. Only connections this instance saw are remembered, so a member connected to another instance is never touched.
 * Repeating is safe: the room releases a connection only while it is still the member's current one.
 */
@Component
class DetachRetries {

    private static final Logger log = LoggerFactory.getLogger(DetachRetries.class);

    // A room lives at most 4 hours and the sweeper deals with what is left of a member after that; an hour of trying is plenty.
    static final Duration GIVE_UP_AFTER = Duration.ofHours(1);
    // The memory held by failures is bounded: past this the oldest are forgotten (a database that is down for long has other problems).
    static final int LIMIT = 10_000;

    private record Lost(UUID userId, UUID roomId, UUID connectionId, Instant failedAt) {
    }

    private final ConcurrentLinkedQueue<Lost> lost = new ConcurrentLinkedQueue<>();
    private final Rooms rooms;
    private final Clock clock;
    private final boolean enabled;

    DetachRetries(Rooms rooms, Clock clock, @Value("${app.watch-party.detach-retry.enabled:true}") boolean enabled) {
        this.rooms = rooms;
        this.clock = clock;
        this.enabled = enabled;
    }

    void remember(UUID userId, UUID roomId, UUID connectionId) {
        lost.add(new Lost(userId, roomId, connectionId, Instant.now(clock)));
        while (lost.size() > LIMIT) {
            lost.poll();
        }
    }

    int pending() {
        return lost.size();
    }

    // fixedDelay, not fixedRate: a slow pass is never overlapped by the next one.
    @Scheduled(fixedDelayString = "${app.watch-party.detach-retry.interval:5s}")
    void retryOnSchedule() {
        if (enabled) {
            retry(Instant.now(clock));
        }
    }

    // The time is a parameter, so a test can walk past the time to give up without waiting.
    void retry(Instant now) {
        for (Lost entry : new ArrayList<>(lost)) {
            if (now.isAfter(entry.failedAt().plus(GIVE_UP_AFTER))) {
                lost.remove(entry);
                log.warn("Gave up releasing the connection of a member of room {}", entry.roomId());
                continue;
            }
            try {
                rooms.detach(entry.userId(), entry.roomId(), entry.connectionId());
                lost.remove(entry);
            } catch (RuntimeException e) {
                log.debug("Could not yet release the connection of a member of room {}: {}", entry.roomId(), e.toString());
            }
        }
    }

}
