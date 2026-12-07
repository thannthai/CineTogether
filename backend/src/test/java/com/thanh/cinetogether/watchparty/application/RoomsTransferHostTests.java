package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidTargetException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// The Host hands the room to another member (docs/design/api.md §2.3 F, requirements FR-ROOM-06): only a connected Host may, and
// only to another member who is connected now. The target is a membership id the client sends, so it is never trusted.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsTransferHostTests {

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

    private UUID insertRoom(UUID hostUserId, String status) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).param("status", status).update();
        return roomId;
    }

    // Returns the membership id, which is what the client sends as the target.
    private UUID insertMember(UUID roomId, UUID userId, String status, String deadline) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (:id, :room, :user, :status, now() - interval '30 minutes', "
                + "now() - interval '30 minutes', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("id", id).param("room", roomId).param("user", userId).param("status", status)
                .param("deadline", deadline).update();
        return id;
    }

    private UUID hostOf(UUID roomId) {
        return jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class).single();
    }

    @Test
    void theHostHandsTheRoomToTheChosenConnectedMember() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID target = insertUser();
        UUID targetMembership = insertMember(roomId, target, "CONNECTED", null);

        TransferResult result = rooms.transferHost(host, roomId, targetMembership);

        assertThat(result.hostUserId()).isEqualTo(target);
        assertThat(hostOf(roomId)).isEqualTo(target);
    }

    // The Host's own choice counts, not the automatic succession order: the member who joined first is not picked.
    @Test
    void theHostChoosesWhoTakesOverNotTheEarliestMember() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        insertMember(roomId, insertUser(), "CONNECTED", null);
        UUID chosen = insertUser();
        UUID chosenMembership = insertMember(roomId, chosen, "CONNECTED", null);

        rooms.transferHost(host, roomId, chosenMembership);

        assertThat(hostOf(roomId)).isEqualTo(chosen);
    }

    // After the transfer the former Host is an ordinary member: Host-only operations are refused to them, allowed to the new Host.
    @Test
    void theFormerHostLosesTheHostControlsAndTheNewHostGetsThem() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID target = insertUser();
        UUID targetMembership = insertMember(roomId, target, "CONNECTED", null);
        rooms.transferHost(host, roomId, targetMembership);

        assertThatThrownBy(() -> rooms.end(host, roomId)).isInstanceOf(HostOnlyException.class);
        rooms.end(target, roomId);
    }

    @Test
    void aTargetWhoIsOnlyReservedIsRefused() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID reservedMembership = insertMember(roomId, insertUser(), "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, reservedMembership))
                .isInstanceOf(InvalidTargetException.class);

        assertThat(hostOf(roomId)).isEqualTo(host);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEFT", "REMOVED", "EXPIRED"})
    void aTargetWithoutASeatIsRefused(String status) {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID formerMembership = insertMember(roomId, insertUser(), status, null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, formerMembership))
                .isInstanceOf(InvalidTargetException.class);

        assertThat(hostOf(roomId)).isEqualTo(host);
    }

    @Test
    void theHostCannotHandTheRoomToThemselves() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        UUID ownMembership = insertMember(roomId, host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, ownMembership)).isInstanceOf(InvalidTargetException.class);
    }

    // A membership id of another room must not work, or a Host could reach into rooms that are not theirs.
    @Test
    void aTargetFromAnotherRoomIsRefused() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID otherHost = insertUser();
        UUID otherRoom = insertRoom(otherHost, "ACTIVE");
        insertMember(otherRoom, otherHost, "CONNECTED", null);
        UUID outsider = insertUser();
        UUID outsiderMembership = insertMember(otherRoom, outsider, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, outsiderMembership))
                .isInstanceOf(InvalidTargetException.class);

        assertThat(hostOf(roomId)).isEqualTo(host);
        assertThat(hostOf(otherRoom)).isEqualTo(otherHost);
    }

    @Test
    void aTargetThatDoesNotExistIsRefused() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, UUID.randomUUID()))
                .isInstanceOf(InvalidTargetException.class);
    }

    @Test
    void aMemberWhoIsNotTheHostCannotTransferTheRoom() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(roomId, member, "CONNECTED", null);
        UUID target = insertMember(roomId, insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(member, roomId, target)).isInstanceOf(HostOnlyException.class);

        assertThat(hostOf(roomId)).isEqualTo(host);
    }

    // The permission is checked before the target: a member with a nonsense target learns nothing about the room's members.
    @Test
    void aMemberWhoIsNotTheHostIsRefusedBeforeTheTargetIsLookedAt() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(roomId, member, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(member, roomId, UUID.randomUUID())).isInstanceOf(HostOnlyException.class);
    }

    @Test
    void aHostWhoIsOnlyReservedCannotTransferTheRoom() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "DISCONNECTED", "20 seconds");
        UUID target = insertMember(roomId, insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, target)).isInstanceOf(HostOnlyException.class);

        assertThat(hostOf(roomId)).isEqualTo(host);
    }

    @Test
    void aStrangerCannotTransferTheRoom() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertMember(roomId, host, "CONNECTED", null);
        UUID target = insertMember(roomId, insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.transferHost(insertUser(), roomId, target))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.transferHost(insertUser(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedRoomIsRefusedAsEnded() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ENDED");
        insertMember(roomId, host, "LEFT", null);

        assertThatThrownBy(() -> rooms.transferHost(host, roomId, UUID.randomUUID())).isInstanceOf(RoomEndedException.class);
    }

}
