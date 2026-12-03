package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;

// Step 2 of the frame (docs/design/watch-party.md §7.4): before the action runs, reservations that ran out become EXPIRED and
// a Host who lost the room is replaced or the room awaits a Host. Rows are inserted with SQL; times are relative to now.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomOperationsNormalizationTests {

    @Autowired
    private RoomOperations operations;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    // An active room well within its deadlines, with the given Host (null: awaiting a Host).
    private UUID insertRoom(UUID hostUserId) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at) "
                + "VALUES (:id, :code, 'PRIVATE', :host, 'ACTIVE', now(), now() + interval '3 hours')")
                .param("id", roomId).param("code", InviteCodes.secure().next()).param("host", hostUserId).update();
        return roomId;
    }

    // joinedAgo: how long ago the member joined. deadline: the reconnect deadline relative to now, or null for CONNECTED.
    private void insertMember(UUID roomId, UUID userId, String status, String joinedAgo, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - CAST(:joined AS interval), "
                + "now() - CAST(:joined AS interval), CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("joined", joinedAgo)
                .param("deadline", deadline).update();
    }

    private String statusOf(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).single();
    }

    private UUID hostOf(UUID roomId) {
        return jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(UUID.class).optional().orElse(null);
    }

    @Test
    void aReservationPastItsDeadlineBecomesExpiredAndItsDeadlineIsCleared() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "CONNECTED", "1 hour", null);
        insertMember(roomId, an, "DISCONNECTED", "30 minutes", "-1 minute");

        operations.run(roomId, (room, now) -> "done");

        assertThat(statusOf(roomId, an)).isEqualTo("EXPIRED");
        // The schema allows an EXPIRED member neither a connection nor a deadline.
        assertThat(jdbc.sql("SELECT reconnect_deadline_at IS NULL AND connection_id IS NULL FROM room_memberships "
                + "WHERE room_id = :room AND user_id = :user").param("room", roomId).param("user", an)
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT status_changed_at > now() - interval '1 minute' FROM room_memberships "
                + "WHERE room_id = :room AND user_id = :user").param("room", roomId).param("user", an)
                .query(Boolean.class).single()).isTrue();
        assertThat(statusOf(roomId, host)).isEqualTo("CONNECTED");
    }

    @Test
    void aReservationStillWithinItsDeadlineIsLeftAlone() {
        UUID host = insertUser();
        UUID linh = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "CONNECTED", "1 hour", null);
        insertMember(roomId, linh, "DISCONNECTED", "30 minutes", "1 minute");

        operations.run(roomId, (room, now) -> "done");

        assertThat(statusOf(roomId, linh)).isEqualTo("DISCONNECTED");
    }

    @Test
    void aHostWhoseReservationRanOutPassesTheRoomToTheEarliestJoinedConnectedMember() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID linh = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "DISCONNECTED", "2 hours", "-5 seconds");
        insertMember(roomId, an, "CONNECTED", "20 minutes", null);
        insertMember(roomId, linh, "CONNECTED", "30 minutes", null);

        operations.run(roomId, (room, now) -> "done");

        assertThat(hostOf(roomId)).isEqualTo(linh);
        assertThat(statusOf(roomId, host)).isEqualTo("EXPIRED");
    }

    @Test
    void aHostWhoseReservationRanOutLeavesTheRoomAwaitingAHostWhenNobodyIsConnected() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "DISCONNECTED", "2 hours", "-5 seconds");
        insertMember(roomId, an, "DISCONNECTED", "1 hour", "1 minute");

        operations.run(roomId, (room, now) -> "done");

        assertThat(hostOf(roomId)).isNull();
        assertThat(statusOf(roomId, host)).isEqualTo("EXPIRED");
        assertThat(statusOf(roomId, an)).isEqualTo("DISCONNECTED");
    }

    @Test
    void aHostStillWithinHisReconnectGraceKeepsTheRoom() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "DISCONNECTED", "2 hours", "20 seconds");
        insertMember(roomId, an, "CONNECTED", "1 hour", null);

        operations.run(roomId, (room, now) -> "done");

        assertThat(hostOf(roomId)).isEqualTo(host);
        assertThat(statusOf(roomId, host)).isEqualTo("DISCONNECTED");
    }

    // The action works on the normalized room: it sees the new Host, never the one who lost the room.
    @Test
    void theActionSeesTheRoomAfterItWasNormalized() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "DISCONNECTED", "2 hours", "-5 seconds");
        insertMember(roomId, an, "CONNECTED", "20 minutes", null);
        AtomicReference<UUID> hostSeenByTheAction = new AtomicReference<>();

        operations.run(roomId, (room, now) -> {
            hostSeenByTheAction.set(room.getHostUserId());
            return "done";
        });

        assertThat(hostSeenByTheAction.get()).isEqualTo(an);
    }

    // If the action fails, the whole transaction is undone, normalization included: nothing is left half done.
    @Test
    void whenTheActionFailsTheNormalizationIsUndoneWithIt() {
        UUID host = insertUser();
        UUID an = insertUser();
        UUID roomId = insertRoom(host);
        insertMember(roomId, host, "CONNECTED", "1 hour", null);
        insertMember(roomId, an, "DISCONNECTED", "30 minutes", "-1 minute");

        assertThatThrownBy(() -> operations.run(roomId, (room, now) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(statusOf(roomId, an)).isEqualTo("DISCONNECTED");
    }

}
