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
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.InvalidTargetException;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// The Host removes a member (docs/design/api.md §2.3 G, requirements FR-ROOM-05, FR-CONN-06): only a connected Host may, only a
// member who holds a seat can be removed, never the Host themself. Removal frees the seat and is not a ban.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsKickTests {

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

    private Map<String, Object> memberRow(UUID membershipId) {
        return jdbc.sql("SELECT status, connection_id, reconnect_deadline_at FROM room_memberships WHERE id = :id")
                .param("id", membershipId).query().singleRow();
    }

    private String statusOf(UUID membershipId) {
        return (String) memberRow(membershipId).get("status");
    }

    @Test
    void theHostRemovesAConnectedMember() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID membership = insertMember(room.id(), insertUser(), "CONNECTED", null);

        rooms.kick(host, room.id(), membership);

        // The schema allows a REMOVED member neither a connection nor a deadline.
        assertThat(memberRow(membership)).containsEntry("status", "REMOVED").containsEntry("connection_id", null)
                .containsEntry("reconnect_deadline_at", null);
    }

    // A reserved member (lost the connection, still holds the seat) can be removed too: the seat is released at once.
    @Test
    void theHostRemovesAMemberWhoIsOnlyReserved() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID membership = insertMember(room.id(), insertUser(), "DISCONNECTED", "20 seconds");

        rooms.kick(host, room.id(), membership);

        assertThat(statusOf(membership)).isEqualTo("REMOVED");
    }

    // Removing releases the seat: a full room has a free slot again for somebody else.
    @Test
    void aRemovedMemberFreesTheirSeat() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID victim = null;
        for (int i = 0; i < 5; i++) {
            victim = insertMember(room.id(), insertUser(), "CONNECTED", null);
        }
        UUID newcomer = insertUser();
        assertThatThrownBy(() -> rooms.join(newcomer, room.inviteCode())).isInstanceOf(RoomFullException.class);

        rooms.kick(host, room.id(), victim);

        assertThat(rooms.join(newcomer, room.inviteCode()).status()).isEqualTo(MembershipStatus.DISCONNECTED);
    }

    // Removal is not a ban (FR-CONN-06): the same user joins again with the code, on the same row with a fresh reservation.
    @Test
    void aRemovedMemberCanJoinAgainWithTheInvitationCode() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        UUID membership = insertMember(room.id(), member, "CONNECTED", null);
        rooms.kick(host, room.id(), membership);

        JoinedRoom joined = rooms.join(member, room.inviteCode());

        assertThat(joined.membershipId()).isEqualTo(membership);
        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
    }

    @Test
    void theHostCannotRemoveThemself() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        UUID ownMembership = insertMember(room.id(), host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), ownMembership)).isInstanceOf(InvalidTargetException.class);

        assertThat(statusOf(ownMembership)).isEqualTo("CONNECTED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEFT", "REMOVED", "EXPIRED"})
    void aTargetWithoutASeatIsRefused(String status) {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID membership = insertMember(room.id(), insertUser(), status, null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), membership)).isInstanceOf(InvalidTargetException.class);

        assertThat(statusOf(membership)).isEqualTo(status);
    }

    // A reservation past its deadline holds no seat (the frame has already marked it EXPIRED), so it is not a valid target.
    @Test
    void aReservationThatRanOutIsRefused() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID membership = insertMember(room.id(), insertUser(), "DISCONNECTED", "-10 seconds");

        assertThatThrownBy(() -> rooms.kick(host, room.id(), membership)).isInstanceOf(InvalidTargetException.class);
    }

    // A membership id of another room must not work, or a Host could remove people from rooms that are not theirs.
    @Test
    void aTargetFromAnotherRoomIsRefused() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID otherHost = insertUser();
        TestRoom otherRoom = insertRoom(otherHost, "ACTIVE");
        insertMember(otherRoom.id(), otherHost, "CONNECTED", null);
        UUID outsiderMembership = insertMember(otherRoom.id(), insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), outsiderMembership)).isInstanceOf(InvalidTargetException.class);

        assertThat(statusOf(outsiderMembership)).isEqualTo("CONNECTED");
    }

    @Test
    void aTargetThatDoesNotExistIsRefused() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), UUID.randomUUID())).isInstanceOf(InvalidTargetException.class);
    }

    @Test
    void aMemberWhoIsNotTheHostCannotRemoveAnyone() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);
        UUID target = insertMember(room.id(), insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(member, room.id(), target)).isInstanceOf(HostOnlyException.class);

        assertThat(statusOf(target)).isEqualTo("CONNECTED");
    }

    // The permission is checked before the target: a member with a nonsense target learns nothing about the room's members.
    @Test
    void aMemberWhoIsNotTheHostIsRefusedBeforeTheTargetIsLookedAt() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID member = insertUser();
        insertMember(room.id(), member, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(member, room.id(), UUID.randomUUID())).isInstanceOf(HostOnlyException.class);
    }

    @Test
    void aHostWhoIsOnlyReservedCannotRemoveAnyone() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "DISCONNECTED", "20 seconds");
        UUID target = insertMember(room.id(), insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), target)).isInstanceOf(HostOnlyException.class);

        assertThat(statusOf(target)).isEqualTo("CONNECTED");
    }

    @Test
    void aStrangerCannotRemoveAnyone() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE");
        insertMember(room.id(), host, "CONNECTED", null);
        UUID target = insertMember(room.id(), insertUser(), "CONNECTED", null);

        assertThatThrownBy(() -> rooms.kick(insertUser(), room.id(), target)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.kick(insertUser(), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedRoomIsRefusedAsEnded() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ENDED");
        insertMember(room.id(), host, "LEFT", null);

        assertThatThrownBy(() -> rooms.kick(host, room.id(), UUID.randomUUID())).isInstanceOf(RoomEndedException.class);
    }

}
