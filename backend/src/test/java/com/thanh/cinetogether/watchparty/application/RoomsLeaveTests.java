package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// Leaving a room of one's own will (docs/design/api.md §2.3 E, watch-party.md §5.2). The rules of the three Host cases are
// tested in LeaveRulesTests; here the effect on the rows: the membership, the Host, the end of the room, the empty-room clock.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsLeaveTests {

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
        // A room always has its playback state (it is created with it).
        jdbc.sql("INSERT INTO room_playback_states (room_id, status, position_ms, reference_at, version) VALUES (:id, 'PAUSED', 0, now(), 0)")
                .param("id", roomId).update();
        return new TestRoom(roomId, code);
    }

    // The deadline is relative to now and only for DISCONNECTED (the table's CHECK requires it).
    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - interval '30 minutes', "
                + "now() - interval '30 minutes', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    private Map<String, Object> roomRow(UUID roomId) {
        return jdbc.sql("SELECT host_user_id, status, end_reason, ended_at, empty_since FROM watch_rooms WHERE id = :id")
                .param("id", roomId).query().singleRow();
    }

    private Map<String, Object> memberRow(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status, connection_id, reconnect_deadline_at FROM room_memberships "
                + "WHERE room_id = :room AND user_id = :user").param("room", roomId).param("user", userId).query().singleRow();
    }

    @Test
    void anOrdinaryMemberLeavesAndTheHostStays() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);

        LeaveResult result = rooms.leave(member, room.id());

        assertThat(result.outcome()).isEqualTo(LeaveResult.Outcome.LEFT);
        assertThat(result.newHostUserId()).isNull();
        // The schema allows a LEFT member neither a connection nor a deadline.
        assertThat(memberRow(room.id(), member)).containsEntry("status", "LEFT")
                .containsEntry("connection_id", null).containsEntry("reconnect_deadline_at", null);
        assertThat(roomRow(room.id())).containsEntry("host_user_id", host).containsEntry("status", "ACTIVE");
    }

    // Case A: somebody else is connected, so the room is handed over.
    @Test
    void theHostLeavingHandsTheRoomToTheConnectedMemberWhoJoinedEarliest() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID successor = insertUser();
        insertMember(room.id(), successor, "CONNECTED", null);

        LeaveResult result = rooms.leave(host, room.id());

        assertThat(result.outcome()).isEqualTo(LeaveResult.Outcome.HOST_TRANSFERRED);
        assertThat(result.newHostUserId()).isEqualTo(successor);
        assertThat(memberRow(room.id(), host)).containsEntry("status", "LEFT");
        assertThat(roomRow(room.id())).containsEntry("host_user_id", successor).containsEntry("status", "ACTIVE");
    }

    // Case B: only a reservation remains. The room stays active with no Host, and the empty-room clock starts.
    @Test
    void theHostLeavingLeavesTheRoomAwaitingAHostWhenOnlyAReservationRemains() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID reserved = insertUser();
        insertMember(room.id(), reserved, "DISCONNECTED", "20 seconds");

        LeaveResult result = rooms.leave(host, room.id());

        assertThat(result.outcome()).isEqualTo(LeaveResult.Outcome.LEFT);
        assertThat(result.newHostUserId()).isNull();
        assertThat(roomRow(room.id())).containsEntry("host_user_id", null).containsEntry("status", "ACTIVE");
        assertThat(roomRow(room.id()).get("empty_since")).isNotNull();
        assertThat(memberRow(room.id(), reserved)).containsEntry("status", "DISCONNECTED");
    }

    // Case C: nobody is left, so the room ends with LAST_MEMBER_LEFT, and that is an answer (200), not a refusal.
    @Test
    void theHostLeavingEndsTheRoomWhenNobodyIsLeft() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);

        LeaveResult result = rooms.leave(host, room.id());

        assertThat(result.outcome()).isEqualTo(LeaveResult.Outcome.ROOM_ENDED);
        assertThat(result.newHostUserId()).isNull();
        assertThat(roomRow(room.id())).containsEntry("status", "ENDED").containsEntry("end_reason", "LAST_MEMBER_LEFT");
        assertThat(roomRow(room.id()).get("ended_at")).isNotNull();
    }

    // The room's clock for an empty room runs from the moment the last connected member goes.
    @Test
    void theLastConnectedMemberLeavingStartsTheEmptyRoomClock() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "DISCONNECTED", "20 seconds");
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);

        rooms.leave(member, room.id());

        assertThat(roomRow(room.id()).get("empty_since")).isNotNull();
    }

    // Leaving twice: after the first time there is no seat left to give up.
    @Test
    void leavingAgainIsRefusedBecauseTheSeatIsGone() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);
        rooms.leave(member, room.id());

        assertThatThrownBy(() -> rooms.leave(member, room.id())).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aStrangerIsRefused() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.leave(insertUser(), room.id())).isInstanceOf(MembershipRequiredException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REMOVED", "EXPIRED"})
    void aMemberWithoutASeatIsRefused(String status) {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID former = insertUser();
        insertMember(room.id(), former, status, null);

        assertThatThrownBy(() -> rooms.leave(former, room.id())).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aMemberWhoLeftCanJoinAgainWithTheInvitationCode() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);
        rooms.leave(member, room.id());

        JoinedRoom joined = rooms.join(member, room.inviteCode());

        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.leave(insertUser(), UUID.randomUUID())).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedRoomIsRefusedAsEnded() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ENDED");
        insertMember(room.id(), host, "LEFT", null);

        assertThatThrownBy(() -> rooms.leave(host, room.id())).isInstanceOf(RoomEndedException.class);
    }

}
