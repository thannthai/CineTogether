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
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.RoomStatus;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// The room snapshot (docs/design/api.md §2.3 C): only a member who holds a seat may read it, and it lists only valid seats.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsSnapshotTests {

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser(String displayName) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, :name, now(), now())")
                .param("id", id).param("name", displayName).update();
        return id;
    }

    // A PRIVATE room with an initial playback state (paused, position 0, no movie); hostUserId may be null (awaiting a Host).
    private UUID insertRoom(UUID hostUserId, String status, String expiresIn) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + CAST(:expires AS interval), CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).param("status", status)
                .param("expires", expiresIn).update();
        jdbc.sql("INSERT INTO room_playback_states (room_id, status, position_ms, reference_at, version) "
                + "VALUES (:id, 'PAUSED', 0, now(), 0)").param("id", roomId).update();
        return roomId;
    }

    private UUID insertActiveRoom(UUID hostUserId) {
        return insertRoom(hostUserId, "ACTIVE", "3 hours");
    }

    // Returns the membership id. The deadline is relative to now and only for DISCONNECTED (the table's CHECK requires it).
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

    @Test
    void aConnectedMemberSeesTheRoomItsMembersItselfAndThePlayback() {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        UUID hostMembership = insertMember(roomId, host, "CONNECTED", null);
        UUID guest = insertUser("Lan");
        UUID guestMembership = insertMember(roomId, guest, "DISCONNECTED", "20 seconds");

        RoomSnapshot snapshot = rooms.snapshot(guest, roomId);

        assertThat(snapshot.room().id()).isEqualTo(roomId);
        assertThat(snapshot.room().status()).isEqualTo(RoomStatus.ACTIVE);
        assertThat(snapshot.room().visibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(snapshot.room().hostUserId()).isEqualTo(host);
        assertThat(snapshot.room().inviteCode()).isEqualTo("code-" + roomId);
        assertThat(snapshot.room().capacity()).isEqualTo(6);
        assertThat(snapshot.room().occupiedSlots()).isEqualTo(2);
        assertThat(snapshot.room().connectedCount()).isEqualTo(1);

        assertThat(snapshot.members()).extracting(RoomSnapshot.Member::membershipId)
                .containsExactlyInAnyOrder(hostMembership, guestMembership);
        assertThat(snapshot.members()).filteredOn(member -> member.userId().equals(host)).singleElement()
                .satisfies(member -> {
                    assertThat(member.displayName()).isEqualTo("Minh");
                    assertThat(member.status()).isEqualTo(MembershipStatus.CONNECTED);
                });

        assertThat(snapshot.me().membershipId()).isEqualTo(guestMembership);
        assertThat(snapshot.me().status()).isEqualTo(MembershipStatus.DISCONNECTED);
        assertThat(snapshot.me().reconnectDeadlineAt()).isNotNull();

        assertThat(snapshot.playback().selection()).isNull();
        assertThat(snapshot.playback().status()).isEqualTo(PlaybackStatus.PAUSED);
        assertThat(snapshot.playback().positionMs()).isZero();
        assertThat(snapshot.playback().version()).isZero();
        assertThat(snapshot.serverTime()).isNotNull();
    }

    @Test
    void thePlaybackCarriesTheChosenMovie() {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        jdbc.sql("UPDATE room_playback_states SET provider_key = 'kkphim', movie_external_id = 'movie-1', "
                + "episode_external_id = 'ep-3' WHERE room_id = :id").param("id", roomId).update();

        RoomSnapshot snapshot = rooms.snapshot(host, roomId);

        assertThat(snapshot.playback().selection()).isEqualTo(new MovieSelection("kkphim", "movie-1", "ep-3"));
    }

    // A reservation that ran out is not a seat: it is neither listed nor counted.
    @Test
    void aReservationThatRanOutIsNeitherListedNorCounted() {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID late = insertUser("Late");
        insertMember(roomId, late, "DISCONNECTED", "-10 seconds");

        RoomSnapshot snapshot = rooms.snapshot(host, roomId);

        assertThat(snapshot.members()).extracting(RoomSnapshot.Member::userId).containsExactly(host);
        assertThat(snapshot.room().occupiedSlots()).isEqualTo(1);
    }

    // Normalization runs first: a Host whose reservation ran out is replaced, and a room with nobody left to lead has none.
    @Test
    void aHostWhoRanOutIsNotShownAsTheHost() {
        UUID host = insertUser("Gone");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "DISCONNECTED", "-10 seconds");
        UUID guest = insertUser("Lan");
        insertMember(roomId, guest, "CONNECTED", null);

        RoomSnapshot snapshot = rooms.snapshot(guest, roomId);

        assertThat(snapshot.room().hostUserId()).isEqualTo(guest);
    }

    @Test
    void aRoomAwaitingAHostHasNoHostUserId() {
        UUID roomId = insertActiveRoom(null);
        UUID guest = insertUser("Lan");
        insertMember(roomId, guest, "DISCONNECTED", "20 seconds");

        RoomSnapshot snapshot = rooms.snapshot(guest, roomId);

        assertThat(snapshot.room().hostUserId()).isNull();
    }

    @Test
    void aStrangerIsRefused() {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "CONNECTED", null);

        assertThatThrownBy(() -> rooms.snapshot(insertUser("Stranger"), roomId))
                .isInstanceOf(MembershipRequiredException.class);
    }

    // Left, removed or ran out: no seat any more, so no snapshot; the reason is not told apart (the same refusal for all).
    @ParameterizedTest
    @ValueSource(strings = {"LEFT", "REMOVED", "EXPIRED"})
    void aMemberWithoutASeatIsRefused(String status) {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID former = insertUser("Former");
        insertMember(roomId, former, status, null);

        assertThatThrownBy(() -> rooms.snapshot(former, roomId)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aMemberWhoseReservationRanOutIsRefused() {
        UUID host = insertUser("Minh");
        UUID roomId = insertActiveRoom(host);
        insertMember(roomId, host, "CONNECTED", null);
        UUID late = insertUser("Late");
        insertMember(roomId, late, "DISCONNECTED", "-10 seconds");

        assertThatThrownBy(() -> rooms.snapshot(late, roomId)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.snapshot(insertUser("Anyone"), UUID.randomUUID()))
                .isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void anEndedRoomIsRefusedAsEnded() {
        UUID host = insertUser("Minh");
        UUID roomId = insertRoom(host, "ENDED", "3 hours");
        insertMember(roomId, host, "LEFT", null);

        assertThatThrownBy(() -> rooms.snapshot(host, roomId)).isInstanceOf(RoomEndedException.class);
    }

}
