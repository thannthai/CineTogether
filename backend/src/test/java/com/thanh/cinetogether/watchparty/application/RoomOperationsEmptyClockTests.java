package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.persistence.RoomMemberships;

// Step 3 of the frame (docs/design/watch-party.md §7.4): after the action, empty_since is set when nobody is connected and cleared
// when somebody is. Rows are inserted with SQL; times are relative to now.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomOperationsEmptyClockTests {

    @Autowired
    private RoomOperations operations;

    @Autowired
    private RoomMemberships memberships;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    // emptyFor: how long the room has been empty, or null while somebody is connected.
    private UUID insertRoom(UUID hostUserId, String emptyFor) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, empty_since) "
                + "VALUES (:id, :code, 'PRIVATE', :host, 'ACTIVE', now(), now() + interval '3 hours', "
                + "CASE WHEN CAST(:empty AS text) IS NULL THEN NULL ELSE now() - CAST(:empty AS interval) END)")
                .param("id", roomId).param("code", InviteCodes.secure().next()).param("host", hostUserId)
                .param("empty", emptyFor).update();
        return roomId;
    }

    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now(), now(), "
                + "CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    private boolean emptySinceIsNull(UUID roomId) {
        return jdbc.sql("SELECT empty_since IS NULL FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(Boolean.class).single();
    }

    private boolean emptySinceIsAround(UUID roomId, String minAgo, String maxAgo) {
        return jdbc.sql("SELECT empty_since BETWEEN now() - CAST(:max AS interval) AND now() - CAST(:min AS interval) "
                + "FROM watch_rooms WHERE id = :id").param("id", roomId).param("min", minAgo).param("max", maxAgo)
                .query(Boolean.class).single();
    }

    @Test
    void aRoomWithSomeoneConnectedHasNoEmptySinceAfterTheOperation() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "5 minutes");
        insertMember(roomId, host, "CONNECTED", null);

        operations.run(roomId, (room, now) -> "done");

        assertThat(emptySinceIsNull(roomId)).isTrue();
    }

    @Test
    void aRoomWithNobodyConnectedStartsItsEmptyClockAtTheOperation() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, null);
        insertMember(roomId, host, "DISCONNECTED", "20 seconds");

        operations.run(roomId, (room, now) -> "done");

        assertThat(emptySinceIsNull(roomId)).isFalse();
        // Around now: not minutes in the past, not in the future.
        assertThat(emptySinceIsAround(roomId, "-1 minute", "1 minute")).isTrue();
    }

    @Test
    void aRoomThatWasAlreadyEmptyKeepsWhenItBecameEmpty() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "10 minutes");
        insertMember(roomId, host, "DISCONNECTED", "20 seconds");

        operations.run(roomId, (room, now) -> "done");

        // Still about ten minutes ago: another operation must not restart the 15 minutes.
        assertThat(emptySinceIsAround(roomId, "9 minutes", "11 minutes")).isTrue();
    }

    // The clock is judged after the action, on what the action did: here it releases the only connected member.
    @Test
    void theClockFollowsWhatTheActionDidToTheMembers() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, null);
        insertMember(roomId, host, "CONNECTED", null);

        operations.run(roomId, (room, now) -> {
            memberships.findByRoomId(room.getId()).forEach(member -> member.expire(now));
            return "done";
        });

        assertThat(emptySinceIsNull(roomId)).isFalse();
        assertThat(emptySinceIsAround(roomId, "-1 minute", "1 minute")).isTrue();
    }

}
