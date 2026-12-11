package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.persistence.RoomSweepQueries;

/**
 * Gives every room that ran out of time the attention a user's request would have given it (watch-party.md §7.4, "timeout handlers").
 * Nothing happens in a room when a deadline passes, so this looks now and then: a cheap query names the rooms that are probably due, and
 * each is then run through {@link RoomOperations}, which locks it and looks again. The sweeper decides nothing itself, so a stale guess (the
 * member reconnected a moment ago) changes nothing, and a lazy ending and a swept one are the same thing.
 */
@Component
public class RoomSweeper {

    private static final Logger log = LoggerFactory.getLogger(RoomSweeper.class);

    private final RoomSweepQueries queries;
    private final RoomOperations operations;
    private final RoomPolicy policy;
    private final Clock clock;
    private final boolean enabled;

    RoomSweeper(RoomSweepQueries queries, RoomOperations operations, RoomPolicy policy, Clock clock,
                @Value("${app.watch-party.sweeper.enabled:true}") boolean enabled) {
        this.queries = queries;
        this.operations = operations;
        this.policy = policy;
        this.clock = clock;
        this.enabled = enabled;
    }

    // fixedDelay, not fixedRate: a slow pass is never overlapped by the next one.
    @Scheduled(fixedDelayString = "${app.watch-party.sweeper.interval:5s}")
    void sweepOnSchedule() {
        if (enabled) {
            sweep(Instant.now(clock));
        }
    }

    // The time is a parameter so a test can look at a moment that has not come yet. Returns how many rooms were looked at.
    public int sweep(Instant now) {
        List<UUID> due;
        try {
            due = queries.findDueRoomIds(now, policy.emptyTimeout());
        } catch (RuntimeException e) {
            log.warn("The sweeper could not look for rooms that ran out of time", e);
            return 0;
        }
        due.forEach(this::process);
        return due.size();
    }

    // One room, one transaction (inside the frame); a failure here must not stop the others, and the next pass tries again.
    void process(UUID roomId) {
        try {
            operations.run(roomId, (room, now) -> null);
        } catch (RuntimeException e) {
            log.warn("The sweeper could not bring room {} up to date", roomId, e);
        }
    }

}
