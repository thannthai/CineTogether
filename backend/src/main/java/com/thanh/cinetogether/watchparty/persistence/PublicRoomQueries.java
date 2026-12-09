package com.thanh.cinetogether.watchparty.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The read-only queries behind the public rooms (database.md §4.4). They take no lock and write nothing, so a room that ran out of
 * time is only filtered or reported, never saved as ENDED. Each selects exactly the columns of {@link PublicRoomRow}.
 */
@Component
public class PublicRoomQueries {

    // A member holds a slot while connected, or reserved with a deadline still ahead (the same rule as the capacity of a room).
    private static final String HOLDS_A_SLOT = "(%1$s.status = 'CONNECTED' OR (%1$s.status = 'DISCONNECTED' "
            + "AND %1$s.reconnect_deadline_at > :now))";

    // The Host's name only while the Host holds a slot: an expired Host's name must not show before cleanup clears the Host.
    private static final String SELECT = """
            SELECT r.id AS room_id, r.created_at, r.status, r.end_reason, r.expires_at, r.empty_since,
                   p.provider_key, p.movie_external_id, p.episode_external_id,
                   (SELECT count(*) FROM room_memberships m WHERE m.room_id = r.id AND %s) AS participant_count,
                   (SELECT u.display_name FROM room_memberships hm JOIN app_users u ON u.id = hm.user_id
                     WHERE hm.room_id = r.id AND hm.user_id = r.host_user_id AND %s) AS host_display_name
            FROM watch_rooms r JOIN room_playback_states p ON p.room_id = r.id
            WHERE r.visibility = 'PUBLIC'
            """.formatted(HOLDS_A_SLOT.formatted("m"), HOLDS_A_SLOT.formatted("hm"));

    private final JdbcClient jdbc;

    PublicRoomQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // A PUBLIC room in any state: the caller tells an ended or expired room from a live one. A PRIVATE room is never found.
    public Optional<PublicRoomRow> findPublic(UUID roomId, Instant now) {
        return jdbc.sql(SELECT + " AND r.id = :id")
                .param("id", roomId).param("now", utc(now))
                .query(PublicRoomQueries::row).optional();
    }

    // The rooms worth joining: ACTIVE, within both deadlines (the empty-room one is "empty since after the cutoff"), and with
    // somebody in them. Newest first; the id breaks ties so pages never overlap.
    public List<PublicRoomRow> listJoinable(Instant now, Instant emptyCutoff, int limit, long offset) {
        return jdbc.sql("SELECT * FROM (" + SELECT + """
                        AND r.status = 'ACTIVE' AND r.expires_at > :now
                        AND (r.empty_since IS NULL OR r.empty_since > :emptyCutoff)) joinable
                        WHERE participant_count >= 1
                        ORDER BY created_at DESC, room_id DESC
                        LIMIT :limit OFFSET :offset
                        """)
                .param("now", utc(now)).param("emptyCutoff", utc(emptyCutoff)).param("limit", limit).param("offset", offset)
                .query(PublicRoomQueries::row).list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static PublicRoomRow row(ResultSet rs, int rowNumber) throws SQLException {
        OffsetDateTime emptySince = rs.getObject("empty_since", OffsetDateTime.class);
        return new PublicRoomRow(
                rs.getObject("room_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getString("status"),
                rs.getString("end_reason"),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                emptySince == null ? null : emptySince.toInstant(),
                rs.getString("provider_key"),
                rs.getString("movie_external_id"),
                rs.getString("episode_external_id"),
                rs.getInt("participant_count"),
                rs.getString("host_display_name"));
    }

}
