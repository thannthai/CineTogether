package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// A connection is lost (watch-party.md §4.2 and §4.3): the member keeps the slot for the grace period, but ONLY if the connection that
// closed is still the member's current one. A late "closed" from a connection that was replaced must not mark the new one as lost.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomsDetachTests {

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
    void theCurrentConnectionClosingKeepsTheSlotForTheGracePeriod() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        rooms.detach(host, roomId, connection);

        Map<String, Object> row = memberRow(roomId, host);
        assertThat(row).containsEntry("status", "DISCONNECTED").containsEntry("connection_id", null);
        assertThat(((java.sql.Timestamp) row.get("reconnect_deadline_at")).toInstant())
                .isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
    }

    // Losing the connection does not take the Host's place: failover only comes when the grace has run out.
    @Test
    void theHostWhoLosesTheConnectionIsStillTheHost() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);
        fixtures.connectedMember(roomId, fixtures.user("Lan"), UUID.randomUUID());

        rooms.detach(host, roomId, connection);

        assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
    }

    // The last connected member goes: the empty-room clock starts (the room lives 15 minutes more, FR-ROOM-11).
    @Test
    void whenNobodyIsConnectedAnymoreTheEmptyRoomClockStarts() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        rooms.detach(host, roomId, connection);

        assertThat(roomRow(roomId).get("empty_since")).isNotNull();
    }

    @Test
    void whileSomebodyElseIsConnectedTheRoomIsNotEmpty() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);
        fixtures.connectedMember(roomId, fixtures.user("Lan"), UUID.randomUUID());

        rooms.detach(host, roomId, connection);

        assertThat(roomRow(roomId).get("empty_since")).isNull();
    }

    // The old device says "closed" after the new one has taken over: ignored, the new connection stays the member's.
    @Test
    void aLateCloseOfAReplacedConnectionChangesNothing() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID oldConnection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, oldConnection);
        UUID newConnection = UUID.randomUUID();
        rooms.attach(host, roomId, newConnection);
        applicationEvents.clear();

        rooms.detach(host, roomId, oldConnection);

        assertThat(memberRow(roomId, host)).containsEntry("status", "CONNECTED").containsEntry("connection_id", newConnection);
        assertThat(applicationEvents.stream(RoomEvent.class)).isEmpty();
    }

    // A member who has left or was removed has no connection any more: the close of their old socket is not news.
    @Test
    void theCloseOfAConnectionOfSomebodyWhoLeftChangesNothing() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID gone = fixtures.user("Gone");
        fixtures.member(roomId, gone, "LEFT", null);

        assertThatCode(() -> rooms.detach(gone, roomId, UUID.randomUUID())).doesNotThrowAnyException();

        assertThat(memberRow(roomId, gone)).containsEntry("status", "LEFT");
    }

    @Test
    void aRoomThatEndedOrIsGoneIsNotAnError() {
        UUID host = fixtures.user("Minh");
        UUID ended = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(ended, host, "LEFT", null);

        assertThatCode(() -> rooms.detach(host, ended, UUID.randomUUID())).doesNotThrowAnyException();
        assertThatCode(() -> rooms.detach(host, UUID.randomUUID(), UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    void theOthersAreToldWhenAMemberIsDisconnected() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        rooms.detach(host, roomId, connection);

        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class)).containsExactly(
                new RoomEvent.RoomChanged(roomId, RoomEvent.Reason.MEMBER_DISCONNECTED, connection));
    }

    // Come back within the grace on a new connection: the slot, the membership and the Host's place are all kept.
    @Test
    void aMemberWhoComesBackWithinTheGraceGetsTheSameMembershipBack() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID first = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, first);
        rooms.detach(host, roomId, first);
        UUID second = UUID.randomUUID();

        rooms.attach(host, roomId, second);

        assertThat(memberRow(roomId, host)).containsEntry("status", "CONNECTED").containsEntry("connection_id", second);
        assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room").param("room", roomId)
                .query(Integer.class).single()).isEqualTo(1);
    }

}
