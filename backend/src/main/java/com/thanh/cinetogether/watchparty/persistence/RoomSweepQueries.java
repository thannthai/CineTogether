package com.thanh.cinetogether.watchparty.persistence;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Finds the rooms the sweeper must look at. It reads without a lock and changes nothing: it only says which rooms have probably run out
 * of time, and the room operation that follows decides for real, under the lock. Every branch is limited to ACTIVE rooms, because an
 * ended room keeps the member rows it had and would otherwise be found again on every pass.
 */
@Component
public class RoomSweepQueries {

    // One branch per kind of deadline, so each can use its own partial index (database.md §4.2); UNION lists a room once.
    private static final String DUE = """
            SELECT r.id FROM watch_rooms r WHERE r.status = 'ACTIVE' AND r.expires_at <= :now
            UNION
            SELECT r.id FROM watch_rooms r WHERE r.status = 'ACTIVE' AND r.empty_since IS NOT NULL AND r.empty_since <= :emptyCutoff
            UNION
            SELECT r.id FROM watch_rooms r JOIN room_memberships m ON m.room_id = r.id
             WHERE r.status = 'ACTIVE' AND m.status = 'DISCONNECTED' AND m.reconnect_deadline_at <= :now
            """;

    private final JdbcClient jdbc;

    RoomSweepQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // The empty-room deadline (empty_since + timeout) has passed when empty_since is at or before now - timeout.
    public List<UUID> findDueRoomIds(Instant now, Duration emptyTimeout) {
        return jdbc.sql(DUE)
                .param("now", utc(now)).param("emptyCutoff", utc(now.minus(emptyTimeout)))
                .query(UUID.class).list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

}
