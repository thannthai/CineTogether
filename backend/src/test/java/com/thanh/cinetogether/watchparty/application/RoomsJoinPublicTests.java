package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// Joining a PUBLIC room by its id (docs/design/api.md §2.3 B, requirements FR-PUB-06): the same rules as joining with the code
// (seat, capacity, reuse of the membership), but a PRIVATE or unknown room is simply "not found", so private rooms cannot be probed.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsJoinPublicTests {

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

    // visibility PUBLIC or PRIVATE; status ACTIVE or ENDED; expiresIn is relative to now. hostUserId may be null (awaiting a Host).
    private UUID insertRoom(UUID hostUserId, String visibility, String status, String expiresIn) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, :visibility, :host, :status, now() - interval '5 hours', "
                + "now() + CAST(:expires AS interval), CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("visibility", visibility).param("host", hostUserId)
                .param("status", status).param("expires", expiresIn).update();
        return roomId;
    }

    private UUID insertPublicRoom(UUID hostUserId) {
        return insertRoom(hostUserId, "PUBLIC", "ACTIVE", "3 hours");
    }

    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - interval '2 hours', "
                + "now() - interval '2 hours', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    private int rowsOf(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(Integer.class).single();
    }

    @Test
    void aNewUserGetsAReservedSeatInAPublicRoom() {
        UUID host = insertUser();
        UUID roomId = insertPublicRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID user = insertUser();

        JoinedRoom joined = rooms.joinPublic(user, roomId);

        assertThat(joined.roomId()).isEqualTo(roomId);
        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(joined.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
    }

    // A PRIVATE room and a room that does not exist must be refused in exactly the same way: the same exception, so one cannot
    // tell by the answer whether a private room has that id.
    @Test
    void aPrivateRoomIsNotFoundAndNoSeatIsReserved() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "PRIVATE", "ACTIVE", "3 hours");
        insertMember(roomId, host, "CONNECTED", null);
        UUID user = insertUser();

        assertThatThrownBy(() -> rooms.joinPublic(user, roomId)).isInstanceOf(RoomNotFoundException.class);

        assertThat(rowsOf(roomId, user)).isZero();
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.joinPublic(insertUser(), UUID.randomUUID())).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedPublicRoomIsRefusedAsEnded() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "PUBLIC", "ENDED", "3 hours");

        assertThatThrownBy(() -> rooms.joinPublic(insertUser(), roomId)).isInstanceOf(RoomEndedException.class);
    }

    // Past its lifetime though nobody has ended it: joining ends it, refuses, and the ending is kept (the same lazy expiry as every
    // operation on a room).
    @Test
    void aPublicRoomPastItsLifetimeIsEndedAndRefused() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "PUBLIC", "ACTIVE", "-1 hour");

        assertThatThrownBy(() -> rooms.joinPublic(insertUser(), roomId)).isInstanceOf(RoomEndedException.class);

        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single())
                .isEqualTo("ENDED");
    }

    @Test
    void aFullPublicRoomIsRefusedAndNoSeatIsReserved() {
        UUID host = insertUser();
        UUID roomId = insertPublicRoom(host);
        for (int i = 0; i < 6; i++) {
            insertMember(roomId, insertUser(), "CONNECTED", null);
        }
        UUID user = insertUser();

        assertThatThrownBy(() -> rooms.joinPublic(user, roomId)).isInstanceOf(RoomFullException.class);

        assertThat(rowsOf(roomId, user)).isZero();
    }

    // The rules after the lookup are the rules of joining with the code: an existing reservation is not extended.
    @Test
    void joiningAgainWhileTheReservationIsHeldDoesNotExtendIt() {
        UUID host = insertUser();
        UUID roomId = insertPublicRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID user = insertUser();
        rooms.joinPublic(user, roomId);
        jdbc.sql("UPDATE room_memberships SET reconnect_deadline_at = now() + interval '5 seconds' WHERE room_id = :room "
                + "AND user_id = :user").param("room", roomId).param("user", user).update();

        JoinedRoom second = rooms.joinPublic(user, roomId);

        assertThat(second.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(5), within(3, ChronoUnit.SECONDS));
        assertThat(rowsOf(roomId, user)).isEqualTo(1);
    }

    // A member who left, and one the Host removed (kick is not a ban), come back by the room id on the same row.
    @Test
    void aMemberWhoLeftOrWasRemovedJoinsAgainOnTheSameRow() {
        UUID host = insertUser();
        UUID roomId = insertPublicRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID left = insertUser();
        UUID removed = insertUser();
        insertMember(roomId, left, "LEFT", null);
        insertMember(roomId, removed, "REMOVED", null);

        assertThat(rooms.joinPublic(left, roomId).status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(rooms.joinPublic(removed, roomId).status()).isEqualTo(MembershipStatus.DISCONNECTED);

        assertThat(rowsOf(roomId, left)).isEqualTo(1);
        assertThat(rowsOf(roomId, removed)).isEqualTo(1);
    }

    // REST Join never makes anyone the Host (FR-PUB-07): in a public room that awaits a Host it stays that way until a connection
    // is established (phase 3).
    @Test
    void joiningAPublicRoomThatAwaitsAHostDoesNotMakeAnyoneTheHost() {
        UUID roomId = insertPublicRoom(null);
        UUID user = insertUser();

        rooms.joinPublic(user, roomId);

        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class)
                .optional()).isEmpty();
    }

}
