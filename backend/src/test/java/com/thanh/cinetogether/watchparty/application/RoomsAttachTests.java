package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// A WebSocket connection is attached to a member (docs/design/api.md §3.1, watch-party.md §4.1 to §4.3): the member becomes CONNECTED through
// that connection, and the Host is only ever made by a connection, never by REST Join.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomsAttachTests {

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    private Map<String, Object> memberRow(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status, connection_id, reconnect_deadline_at FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query().singleRow();
    }

    private Map<String, Object> roomRow(UUID roomId) {
        return jdbc.sql("SELECT host_user_id, empty_since, status FROM watch_rooms WHERE id = :id").param("id", roomId).query().singleRow();
    }

    @Test
    void aReservedMemberBecomesConnectedThroughTheNewConnection() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).emptyAgo("2 minutes").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");
        UUID connection = UUID.randomUUID();

        AttachedConnection attached = rooms.attach(host, roomId, connection);

        assertThat(memberRow(roomId, host)).containsEntry("status", "CONNECTED").containsEntry("connection_id", connection)
                .containsEntry("reconnect_deadline_at", null);
        // Somebody is connected now, so the empty-room clock stops.
        assertThat(roomRow(roomId)).containsEntry("empty_since", null);
        assertThat(attached.replacedConnectionId()).isNull();
        assertThat(attached.snapshot().me().status()).isEqualTo(MembershipStatus.CONNECTED);
        assertThat(attached.snapshot().room().connectedCount()).isEqualTo(1);
    }

    // The Host who comes back within the grace is still the Host: nothing was handed over.
    @Test
    void theHostWhoComesBackWithinTheGraceStaysTheHost() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");
        UUID other = fixtures.user("Lan");
        fixtures.connectedMember(roomId, other, UUID.randomUUID());

        AttachedConnection attached = rooms.attach(host, roomId, UUID.randomUUID());

        assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
        assertThat(attached.snapshot().room().hostUserId()).isEqualTo(host);
    }

    @Test
    void aMemberDoesNotTakeTheRoomFromTheHost() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");

        rooms.attach(guest, roomId, UUID.randomUUID());

        assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
    }

    // FR-HOST-07: a room that awaits a Host gets one when the first member attaches; REST Join alone never did.
    @Test
    void theFirstMemberToAttachToARoomAwaitingAHostBecomesTheHost() {
        UUID roomId = fixtures.room("PUBLIC", null).insert();
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");

        AttachedConnection attached = rooms.attach(guest, roomId, UUID.randomUUID());

        assertThat(roomRow(roomId)).containsEntry("host_user_id", guest);
        assertThat(attached.snapshot().room().hostUserId()).isEqualTo(guest);
    }

    // The same user from another device: the new connection takes over, and the old one is named so it can be told and closed.
    @Test
    void aSecondConnectionOfTheSameMemberReplacesTheFirst() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID first = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, first);
        UUID second = UUID.randomUUID();

        AttachedConnection attached = rooms.attach(host, roomId, second);

        assertThat(attached.replacedConnectionId()).isEqualTo(first);
        assertThat(memberRow(roomId, host)).containsEntry("status", "CONNECTED").containsEntry("connection_id", second);
        // Replacing is not failover: the Host is the Host still, and there is still one membership.
        assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room").param("room", roomId)
                .query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void aMemberWhoseReservationRanOutCannotAttach() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID late = fixtures.user("Late");
        fixtures.member(roomId, late, "DISCONNECTED", "-5 seconds");

        assertThatThrownBy(() -> rooms.attach(late, roomId, UUID.randomUUID())).isInstanceOf(MembershipRequiredException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEFT", "REMOVED", "EXPIRED"})
    void aMemberWithoutASeatCannotAttach(String status) {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID former = fixtures.user("Former");
        fixtures.member(roomId, former, status, null);

        assertThatThrownBy(() -> rooms.attach(former, roomId, UUID.randomUUID())).isInstanceOf(MembershipRequiredException.class);
        assertThat(memberRow(roomId, former)).containsEntry("status", status);
    }

    @Test
    void aStrangerCannotAttach() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThatThrownBy(() -> rooms.attach(fixtures.user("Stranger"), roomId, UUID.randomUUID()))
                .isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aLateAttachmentCannotReviveAnEndedRoom() {
        UUID host = fixtures.user("Minh");
        UUID ended = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(ended, host, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> rooms.attach(host, ended, UUID.randomUUID())).isInstanceOf(RoomEndedException.class);
        assertThat(memberRow(ended, host)).containsEntry("status", "DISCONNECTED");
    }

    // The room ran out of time without anybody ending it: the attachment ends it (and does not revive it), and the ending is kept.
    @Test
    void aRoomPastItsDeadlineIsEndedByTheAttachmentAndRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 hour").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> rooms.attach(host, roomId, UUID.randomUUID())).isInstanceOf(RoomEndedException.class);

        assertThat(roomRow(roomId)).containsEntry("status", "ENDED");
        assertThat(memberRow(roomId, host)).containsEntry("status", "DISCONNECTED");
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.attach(fixtures.user("Anyone"), UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(RoomNotFoundException.class);
    }

    // ---- what the others are told (after the commit) ----

    @Test
    void aMemberWhoConnectsIsAnnouncedToTheOthersButNotToThemselves() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");
        UUID connection = UUID.randomUUID();

        rooms.attach(guest, roomId, connection);

        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class)).containsExactly(
                new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_RECONNECTED, connection));
    }

    @Test
    void aNewHostIsAnnouncedToo() {
        UUID roomId = fixtures.room("PUBLIC", null).insert();
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");
        UUID connection = UUID.randomUUID();

        rooms.attach(guest, roomId, connection);

        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class).map(RoomEvent.RoomChanged::reason)).containsExactly(
                RoomEvent.Reason.MEMBER_RECONNECTED, RoomEvent.Reason.HOST_CHANGED);
    }

    // The same member on another device was connected already: nobody joined or left, so there is nothing to announce.
    @Test
    void replacingAConnectionAnnouncesNothing() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        rooms.attach(host, roomId, UUID.randomUUID());

        assertThat(applicationEvents.stream(RoomEvent.class)).isEmpty();
    }

    // A refused attachment has changed nothing, so it announces nothing.
    @Test
    void aRefusedAttachmentAnnouncesNothing() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThatThrownBy(() -> rooms.attach(fixtures.user("Stranger"), roomId, UUID.randomUUID()));

        assertThat(applicationEvents.stream(RoomEvent.class)).isEmpty();
    }

}
