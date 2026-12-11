package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;

// The playback while nobody holds the remote: it is paused where it had got to when the Host's connection is lost, or when the Host
// leaves and nobody connected can take over; so the room restarts together, from one point, when the Host (or the next one) presses play.
// A Host who hands the room over on purpose, and a member who is not the Host, change nothing.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomsHostGonePauseTests {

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

    private Map<String, Object> playbackRow(UUID roomId) {
        return jdbc.sql("SELECT status, position_ms, version, reference_at FROM room_playback_states WHERE room_id = :id")
                .param("id", roomId).query().singleRow();
    }

    // A room that has been playing for 10 seconds from 5 seconds in, at version 3, with the Host connected.
    private record Playing(UUID roomId, UUID host, UUID hostConnection) {
    }

    private Playing aPlayingRoom() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PLAYING", 5_000, 3, "10 seconds").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);
        return new Playing(roomId, host, connection);
    }

    @Test
    void whenTheHostsConnectionIsLostThePlaybackPausesWhereItHadGotTo() {
        Playing room = aPlayingRoom();

        rooms.detach(room.host(), room.roomId(), room.hostConnection());

        Map<String, Object> row = playbackRow(room.roomId());
        assertThat(row).containsEntry("status", "PAUSED").containsEntry("version", 4L);
        // Played for about ten seconds since the reference, so it stopped at about fifteen.
        assertThat((Long) row.get("position_ms")).isBetween(14_500L, 16_500L);
        assertThat(((java.sql.Timestamp) row.get("reference_at")).toInstant()).isCloseTo(Instant.now(), within(10, ChronoUnit.SECONDS));
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class).map(event -> event.state().status()))
                .containsExactly(PlaybackStatus.PAUSED);
    }

    @Test
    void aHostWhoStaysDisconnectedStillHoldsTheRoomAndTheSeat() {
        Playing room = aPlayingRoom();

        rooms.detach(room.host(), room.roomId(), room.hostConnection());

        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", room.roomId()).query(UUID.class).single()).isEqualTo(room.host());
    }

    @Test
    void aPlaybackThatIsAlreadyPausedIsLeftAlone() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PAUSED", 5_000, 3, "10 seconds").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        rooms.detach(host, roomId, connection);

        assertThat(playbackRow(roomId)).containsEntry("status", "PAUSED").containsEntry("version", 3L).containsEntry("position_ms", 5_000L);
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).isEmpty();
    }

    @Test
    void aMemberWhoIsNotTheHostLosingTheirConnectionChangesNothing() {
        Playing room = aPlayingRoom();
        UUID viewer = fixtures.user("Lan");
        UUID viewerConnection = UUID.randomUUID();
        fixtures.connectedMember(room.roomId(), viewer, viewerConnection);

        rooms.detach(viewer, room.roomId(), viewerConnection);

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PLAYING").containsEntry("version", 3L);
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).isEmpty();
    }

    // The Host opened the room somewhere else: the old connection's late "closed" is not the Host being gone.
    @Test
    void theLateCloseOfAReplacedHostConnectionChangesNothing() {
        Playing room = aPlayingRoom();

        rooms.detach(room.host(), room.roomId(), UUID.randomUUID());

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PLAYING").containsEntry("version", 3L);
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).isEmpty();
    }

    @Test
    void aHostWhoHandsTheRoomOverByLeavingLeavesThePlaybackRunning() {
        Playing room = aPlayingRoom();
        UUID successor = fixtures.user("Lan");
        fixtures.connectedMember(room.roomId(), successor, UUID.randomUUID());

        rooms.leave(room.host(), room.roomId());

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PLAYING").containsEntry("version", 3L);
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).isEmpty();
    }

    @Test
    void aHostWhoLeavesWithNobodyConnectedToTakeOverPausesThePlayback() {
        Playing room = aPlayingRoom();
        fixtures.member(room.roomId(), fixtures.user("Lan"), "DISCONNECTED", "20 seconds");

        rooms.leave(room.host(), room.roomId());

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PAUSED").containsEntry("version", 4L);
        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).hasSize(1);
    }

    @Test
    void aMemberWhoIsNotTheHostLeavingChangesNothing() {
        Playing room = aPlayingRoom();
        UUID viewer = fixtures.user("Lan");
        fixtures.connectedMember(room.roomId(), viewer, UUID.randomUUID());

        rooms.leave(viewer, room.roomId());

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PLAYING").containsEntry("version", 3L);
    }

}
