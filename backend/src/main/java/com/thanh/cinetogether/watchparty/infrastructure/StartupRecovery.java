package com.thanh.cinetogether.watchparty.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;

/**
 * Startup recovery (watch-party.md §3). Connections live only in memory, so a backend that has just started holds none; yet the database
 * may still say that members are CONNECTED (the previous run ended without saying goodbye). Before the first WebSocket is accepted, every
 * such member becomes DISCONNECTED with a fresh reservation (the usual grace period, so they can reconnect), and every active room with
 * nobody connected starts its empty-room clock now (the downtime is not counted against the room). A playback that was running is
 * stopped where it had got to, since nobody is left to hold the remote.
 */
@Component
public class StartupRecovery implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(StartupRecovery.class);

    private final JdbcClient jdbc;
    private final RoomPolicy policy;
    private final TransactionTemplate transaction;

    StartupRecovery(JdbcClient jdbc, RoomPolicy policy, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.policy = policy;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // Runs once all beans exist (the database is migrated) and before the web server starts taking connections.
    @Override
    public void afterSingletonsInstantiated() {
        // A repair, not a condition for starting: if it fails the application still starts (a room that cannot be repaired is better than no
        // application at all, which would fail the same way at every restart), and the failure is in the log to be looked at.
        try {
            int members = recover();
            if (members > 0) {
                log.info("Startup recovery: {} members who were connected are now waiting to reconnect.", members);
            }
        } catch (RuntimeException e) {
            log.error("Startup recovery failed; members who were connected may stay so until they reconnect or the room ends.", e);
        }
    }

    // Returns how many members were found CONNECTED. One short transaction; no room lock is needed because nothing else is running yet.
    // The time is the database's own ({@code now()}): this runs while the application is still starting, and one moment for both updates.
    public int recover() {
        long graceSeconds = policy.reconnectGrace().toSeconds();
        Integer members = transaction.execute(status -> {
            int converted = jdbc.sql("""
                            UPDATE room_memberships
                               SET status = 'DISCONNECTED', connection_id = NULL,
                                   reconnect_deadline_at = now() + make_interval(secs => :graceSeconds), status_changed_at = now()
                             WHERE status = 'CONNECTED'
                            """)
                    .param("graceSeconds", graceSeconds).update();
            // After the update nobody is CONNECTED, so every active room whose clock is not running is now empty.
            jdbc.sql("""
                            UPDATE watch_rooms r SET empty_since = now()
                             WHERE r.status = 'ACTIVE' AND r.empty_since IS NULL
                               AND NOT EXISTS (SELECT 1 FROM room_memberships m WHERE m.room_id = r.id AND m.status = 'CONNECTED')
                            """)
                    .update();
            // Nobody is connected, so nobody holds the remote: a playback that was running stops where it had got to, like when the Host's
            // connection is lost (the version goes up by one, as with any change).
            jdbc.sql("""
                            UPDATE room_playback_states p
                               SET status = 'PAUSED',
                                   position_ms = LEAST(:maxPosition, LEAST(p.position_ms, :maxPosition)
                                           + LEAST(:maxPosition, GREATEST(0, (extract(epoch FROM (now() - p.reference_at)) * 1000)::bigint))),
                                   reference_at = now(), version = p.version + 1
                              FROM watch_rooms r
                             WHERE r.id = p.room_id AND r.status = 'ACTIVE' AND p.status = 'PLAYING'
                            """)
                    .param("maxPosition", PlaybackState.MAX_POSITION_MS).update();
            return converted;
        });
        return members == null ? 0 : members;
    }

}
