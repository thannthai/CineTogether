package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// The Host ends the room (docs/design/api.md §2.3 H): only a connected Host may, and an ended room refuses everything after.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsEndTests {

    private record TestRoom(UUID id, String inviteCode) {
    }

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    private TestRoom insertRoom(UUID hostUserId, String status) {
        UUID roomId = UUID.randomUUID();
        String code = InviteCodes.secure().next();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", code).param("host", hostUserId).param("status", status).update();
        return new TestRoom(roomId, code);
    }

    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - interval '30 minutes', "
                + "now() - interval '30 minutes', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    private Map<String, Object> roomRow(UUID roomId) {
        return jdbc.sql("SELECT status, end_reason, ended_at FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query().singleRow();
    }

    @Test
    void aConnectedHostEndsTheRoom() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        insertMember(room.id(), insertUser(), "CONNECTED", null);

        rooms.end(host, room.id());

        assertThat(roomRow(room.id())).containsEntry("status", "ENDED").containsEntry("end_reason", "HOST_ENDED");
        assertThat(roomRow(room.id()).get("ended_at")).isNotNull();
    }

    // Once the room has ended, nobody can join it with the code any more.
    @Test
    void aRoomTheHostEndedCannotBeJoinedAgain() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        rooms.end(host, room.id());

        assertThatThrownBy(() -> rooms.join(insertUser(), room.inviteCode())).isInstanceOf(RoomEndedException.class);
    }

    @Test
    void aHostWhoIsOnlyReservedCannotEndTheRoom() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> rooms.end(host, room.id())).isInstanceOf(HostOnlyException.class);

        assertThat(roomRow(room.id())).containsEntry("status", "ACTIVE");
    }

    @Test
    void aMemberWhoIsNotTheHostCannotEndTheRoom() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.end(member, room.id())).isInstanceOf(HostOnlyException.class);

        assertThat(roomRow(room.id())).containsEntry("status", "ACTIVE");
    }

    @Test
    void aStrangerCannotEndTheRoom() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.end(insertUser(), room.id())).isInstanceOf(MembershipRequiredException.class);

        assertThat(roomRow(room.id())).containsEntry("status", "ACTIVE");
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.end(insertUser(), UUID.randomUUID())).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void aRoomThatAlreadyEndedIsRefusedAsEnded() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ENDED");
        insertMember(room.id(), host, "LEFT", null);

        assertThatThrownBy(() -> rooms.end(host, room.id())).isInstanceOf(RoomEndedException.class);
    }

}
