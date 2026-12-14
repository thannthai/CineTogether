package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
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
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.persistence.RoomSweepQueries;

// The sweeper (watch-party.md §7.4, "timeout handlers"): it gives a room the attention it would have got from a user's request, so a room
// that ran out of time is ended, a reservation that ran out is released and a Host who lost the room is replaced, even when nobody touches it.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomSweeperTests {

    @Autowired
    private RoomSweeper sweeper;

    @Autowired
    private Rooms rooms;

    @Autowired
    private RoomSweepQueries queries;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    private Map<String, Object> roomRow(UUID roomId) {
        return jdbc.sql("SELECT status, end_reason, host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query().singleRow();
    }

    private String memberStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", roomId)
                .param("user", userId).query(String.class).single();
    }

    @Test
    void aRoomPastItsMaximumLifetimeEndsAndEveryoneIsTold() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        sweeper.sweep(Instant.now());

        assertThat(roomRow(roomId)).containsEntry("status", "ENDED").containsEntry("end_reason", "MAX_LIFETIME");
        assertThat(applicationEvents.stream(RoomEvent.RoomEnded.class))
                .containsExactly(new RoomEvent.RoomEnded(roomId, EndReason.MAX_LIFETIME));
    }

    @Test
    void aRoomEmptyForTooLongEndsWithItsOwnReason() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).emptyAgo("16 minutes").insert();

        sweeper.sweep(Instant.now());

        assertThat(roomRow(roomId)).containsEntry("status", "ENDED").containsEntry("end_reason", "EMPTY_TIMEOUT");
    }

    @Test
    void aReservationThatRanOutIsReleased() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "-1 second");

        sweeper.sweep(Instant.now());

        assertThat(memberStatus(roomId, guest)).isEqualTo("EXPIRED");
        assertThat(roomRow(roomId)).containsEntry("status", "ACTIVE").containsEntry("host_user_id", host);
        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class).map(RoomEvent.RoomChanged::reason))
                .containsExactly(RoomEvent.Reason.MEMBER_EXPIRED);
        // Who lost the seat is told too, so the call of the room can let them go.
        assertThat(applicationEvents.stream(RoomEvent.MemberExpired.class)).containsExactly(new RoomEvent.MemberExpired(roomId, guest));
    }

    // The case that matters most: people who only watch touch nothing, so without the sweeper nobody would be told the Host is gone.
    @Test
    void aHostWhoRanOutIsReplacedByAConnectedMemberAndTheRoomIsTold() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "-1 second");
        UUID viewer = fixtures.user("Lan");
        fixtures.connectedMember(roomId, viewer, UUID.randomUUID());

        sweeper.sweep(Instant.now());

        assertThat(roomRow(roomId)).containsEntry("host_user_id", viewer);
        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class).map(RoomEvent.RoomChanged::reason))
                .contains(RoomEvent.Reason.HOST_CHANGED);
    }

    @Test
    void aHostWhoRanOutWithNobodyToTakeOverLeavesTheRoomAwaitingAHost() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).emptyAgo("1 minute").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "-1 second");

        sweeper.sweep(Instant.now());

        assertThat(roomRow(roomId)).containsEntry("status", "ACTIVE").containsEntry("host_user_id", null);
        assertThat(memberStatus(roomId, host)).isEqualTo("EXPIRED");
    }

    @Test
    void aRoomWithNothingDueIsLeftAlone() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        int swept = sweeper.sweep(Instant.now());

        assertThat(swept).isZero();
        assertThat(roomRow(roomId)).containsEntry("status", "ACTIVE");
        assertThat(applicationEvents.stream(RoomEvent.class)).isEmpty();
    }

    @Test
    void whatWasDoneIsNotDoneAgainOnTheNextPass() {
        UUID host = fixtures.user("Minh");
        fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        UUID second = fixtures.room("PRIVATE", host).insert();
        fixtures.member(second, host, "DISCONNECTED", "-1 second");
        fixtures.member(second, fixtures.user("Lan"), "CONNECTED", null);

        assertThat(sweeper.sweep(Instant.now())).isEqualTo(2);
        assertThat(sweeper.sweep(Instant.now())).isZero();
    }

    // A timer is a guess made earlier. The sweeper looked, found a reservation that had run out, and then the member reconnected before it
    // got to the room: the room operation looks again under the lock, and now there is nothing to do.
    @Test
    void aMemberWhoReconnectsAfterTheSweeperLookedIsNotExpired() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        // The reservation ends in 3 seconds; the sweeper's list is made once it has.
        fixtures.member(roomId, guest, "DISCONNECTED", "3 seconds");
        Instant afterTheDeadline = Instant.now().plusSeconds(5);
        List<UUID> found = queries.findDueRoomIds(afterTheDeadline, java.time.Duration.ofMinutes(15));
        assertThat(found).containsExactly(roomId);

        // In between, the member comes back, in time.
        rooms.attach(guest, roomId, UUID.randomUUID());
        sweeper.process(roomId);

        assertThat(memberStatus(roomId, guest)).isEqualTo("CONNECTED");
        assertThat(roomRow(roomId)).containsEntry("status", "ACTIVE");
        assertThat(applicationEvents.stream(RoomEvent.RoomChanged.class).map(RoomEvent.RoomChanged::reason))
                .doesNotContain(RoomEvent.Reason.MEMBER_EXPIRED);
    }

}
