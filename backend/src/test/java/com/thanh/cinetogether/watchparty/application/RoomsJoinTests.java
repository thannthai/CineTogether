package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.InvalidInviteException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;

// Joining by invitation code (docs/design/api.md §2.3 B, watch-party.md §4.1): a reserved seat, the same row when a user comes back,
// no extension of a reservation, the capacity checked. Rows are inserted with SQL; times are relative to now.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsJoinTests {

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

    // status ACTIVE or ENDED; expiresIn is relative to now (a negative value is a room past its lifetime).
    private TestRoom insertRoom(UUID hostUserId, String status, String expiresIn) {
        UUID roomId = UUID.randomUUID();
        String code = InviteCodes.secure().next();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '5 hours', "
                + "now() + CAST(:expires AS interval), CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", code).param("host", hostUserId).param("status", status)
                .param("expires", expiresIn).update();
        return new TestRoom(roomId, code);
    }

    private TestRoom insertActiveRoom(UUID hostUserId) {
        return insertRoom(hostUserId, "ACTIVE", "3 hours");
    }

    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - interval '2 hours', "
                + "now() - interval '2 hours', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    // Fills the room: one connected member per slot but the last ones, which are reservations still held.
    private void fillRoom(UUID roomId, int connected, int reserved) {
        for (int i = 0; i < connected; i++) {
            insertMember(roomId, insertUser(), "CONNECTED", null);
        }
        for (int i = 0; i < reserved; i++) {
            insertMember(roomId, insertUser(), "DISCONNECTED", "20 seconds");
        }
    }

    private String statusOf(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).optional().orElse(null);
    }

    private int rowsOf(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(Integer.class).single();
    }

    @Test
    void aNewUserGetsAReservedSeatForThirtySeconds() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        UUID user = insertUser();

        JoinedRoom joined = rooms.join(user, room.inviteCode());

        assertThat(joined.roomId()).isEqualTo(room.id());
        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(joined.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
        assertThat(statusOf(room.id(), user)).isEqualTo("DISCONNECTED");
    }

    @Test
    void anUnknownInvitationCodeIsRefused() {
        assertThatThrownBy(() -> rooms.join(insertUser(), "no-such-code")).isInstanceOf(InvalidInviteException.class);
    }

    // Repeating Join must not keep a reservation alive for ever: only a new reservation gets the thirty seconds.
    @Test
    void joiningAgainWhileTheReservationIsHeldDoesNotExtendIt() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        UUID user = insertUser();
        rooms.join(user, room.inviteCode());
        jdbc.sql("UPDATE room_memberships SET reconnect_deadline_at = now() + interval '5 seconds' WHERE room_id = :room "
                + "AND user_id = :user").param("room", room.id()).param("user", user).update();

        JoinedRoom second = rooms.join(user, room.inviteCode());

        assertThat(second.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(5), within(3, ChronoUnit.SECONDS));
        assertThat(rowsOf(room.id(), user)).isEqualTo(1);
    }

    @Test
    void aConnectedMemberJoiningAgainKeepsBeingConnected() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);

        JoinedRoom joined = rooms.join(host, room.inviteCode());

        assertThat(joined.status()).isEqualTo(MembershipStatus.CONNECTED);
        assertThat(joined.reconnectDeadlineAt()).isNull();
        assertThat(statusOf(room.id(), host)).isEqualTo("CONNECTED");
    }

    // A member who left, was removed (kick is not a ban) or ran out comes back on the same row, with a fresh reservation.
    @ParameterizedTest
    @ValueSource(strings = {"LEFT", "REMOVED", "EXPIRED"})
    void aMemberWhoLostTheSeatComesBackOnTheSameRowWithAFreshReservation(String oldStatus) {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        UUID user = insertUser();
        insertMember(room.id(), user, oldStatus, null);
        UUID oldRow = jdbc.sql("SELECT id FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", room.id()).param("user", user).query(UUID.class).single();

        JoinedRoom joined = rooms.join(user, room.inviteCode());

        assertThat(joined.membershipId()).isEqualTo(oldRow);
        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(joined.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
        assertThat(rowsOf(room.id(), user)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT joined_at > now() - interval '1 minute' FROM room_memberships WHERE id = :id")
                .param("id", oldRow).query(Boolean.class).single()).isTrue();
    }

    // The reservation ran out but nobody has saved that yet: Join sees it as expired and gives a fresh one.
    @Test
    void aReservationPastItsDeadlineIsReplacedByAFreshOne() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        UUID user = insertUser();
        insertMember(room.id(), user, "DISCONNECTED", "-1 minute");

        JoinedRoom joined = rooms.join(user, room.inviteCode());

        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(joined.reconnectDeadlineAt()).isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
        assertThat(rowsOf(room.id(), user)).isEqualTo(1);
    }

    @Test
    void aFullRoomRefusesANewUserAndWritesNothingForThem() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        fillRoom(room.id(), 3, 2);
        UUID user = insertUser();

        assertThatThrownBy(() -> rooms.join(user, room.inviteCode())).isInstanceOf(RoomFullException.class);

        assertThat(rowsOf(room.id(), user)).isZero();
    }

    // FR-CONN-08: a reservation that ran out frees its slot at once, so the room is not full for the newcomer.
    @Test
    void aReservationThatRanOutDoesNotFillTheRoom() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        fillRoom(room.id(), 4, 0);
        insertMember(room.id(), insertUser(), "DISCONNECTED", "-1 minute");
        UUID user = insertUser();

        JoinedRoom joined = rooms.join(user, room.inviteCode());

        assertThat(joined.status()).isEqualTo(MembershipStatus.DISCONNECTED);
    }

    // The member already has a seat: Join does not need a free one.
    @Test
    void aFullRoomStillAnswersAMemberWhoAlreadyHasASeat() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        fillRoom(room.id(), 5, 0);

        assertThat(rooms.join(host, room.inviteCode()).status()).isEqualTo(MembershipStatus.CONNECTED);
    }

    @Test
    void aMemberWhoLeftCannotComeBackToAFullRoom() {
        UUID host = insertUser();
        TestRoom room = insertActiveRoom(host);
        insertMember(room.id(), host, "CONNECTED", null);
        fillRoom(room.id(), 5, 0);
        UUID user = insertUser();
        insertMember(room.id(), user, "LEFT", null);

        assertThatThrownBy(() -> rooms.join(user, room.inviteCode())).isInstanceOf(RoomFullException.class);

        assertThat(statusOf(room.id(), user)).isEqualTo("LEFT");
    }

    @Test
    void anEndedRoomIsRefusedWithItsReason() {
        TestRoom room = insertRoom(null, "ENDED", "3 hours");

        assertThatThrownBy(() -> rooms.join(insertUser(), room.inviteCode()))
                .isInstanceOfSatisfying(RoomEndedException.class, e -> assertThat(e.getReason()).isEqualTo(EndReason.HOST_ENDED));
    }

    // The refusal is raised after the transaction is done: the ending it wrote is kept.
    @Test
    void aRoomPastItsLifetimeIsEndedAndRefusedAndTheEndingIsKept() {
        UUID host = insertUser();
        TestRoom room = insertRoom(host, "ACTIVE", "-1 hour");

        assertThatThrownBy(() -> rooms.join(insertUser(), room.inviteCode()))
                .isInstanceOfSatisfying(RoomEndedException.class, e -> assertThat(e.getReason()).isEqualTo(EndReason.MAX_LIFETIME));

        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", room.id()).query(String.class).single())
                .isEqualTo("ENDED");
    }

    // REST Join only reserves a seat: only a WebSocket attachment can make somebody Host (watch-party.md §5.2).
    @Test
    void joiningNeverMakesAnyoneHost() {
        TestRoom room = insertActiveRoom(null);

        rooms.join(insertUser(), room.inviteCode());

        assertThat(jdbc.sql("SELECT host_user_id IS NULL FROM watch_rooms WHERE id = :id").param("id", room.id())
                .query(Boolean.class).single()).isTrue();
    }

}
