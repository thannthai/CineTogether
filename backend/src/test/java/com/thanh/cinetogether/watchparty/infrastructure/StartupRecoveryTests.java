package com.thanh.cinetogether.watchparty.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.within;

import java.sql.Timestamp;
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
import org.springframework.transaction.PlatformTransactionManager;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;

// Startup recovery (docs/design/watch-party.md §3): connections live only in memory, so after a restart no member can really be connected.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class StartupRecoveryTests {

    @Autowired
    private StartupRecovery recovery;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    private Map<String, Object> memberRow(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status, connection_id, reconnect_deadline_at FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query().singleRow();
    }

    private Instant emptySince(UUID roomId) {
        Timestamp value = jdbc.sql("SELECT empty_since FROM watch_rooms WHERE id = :id").param("id", roomId).query(Timestamp.class).optional().orElse(null);
        return value == null ? null : value.toInstant();
    }

    @Test
    void everyConnectedMemberWaitsToReconnectForTheGracePeriod() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        fixtures.connectedMember(roomId, guest, UUID.randomUUID());

        int converted = recovery.recover();

        assertThat(converted).isEqualTo(2);
        for (UUID user : new UUID[] {host, guest}) {
            Map<String, Object> row = memberRow(roomId, user);
            assertThat(row).containsEntry("status", "DISCONNECTED").containsEntry("connection_id", null);
            assertThat(((Timestamp) row.get("reconnect_deadline_at")).toInstant()).isCloseTo(Instant.now().plusSeconds(30), within(5, ChronoUnit.SECONDS));
        }
    }

    // The Host is still the Host and the membership is the same: only the connection is gone.
    @Test
    void theHostAndTheMembershipsAreKept() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        recovery.recover();

        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class).single()).isEqualTo(host);
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :id").param("id", roomId).query(Integer.class).single()).isEqualTo(1);
    }

    // Nobody can be connected now, so a room whose empty-room clock was stopped starts it: from this moment, not from before the restart.
    @Test
    void aRoomWithNobodyConnectedStartsItsEmptyRoomClock() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        assertThat(emptySince(roomId)).isNull();

        recovery.recover();

        assertThat(emptySince(roomId)).isCloseTo(Instant.now(), within(5, ChronoUnit.SECONDS));
    }

    // A room that had been empty for a while keeps its clock: the downtime is not hidden, nor counted twice.
    @Test
    void aRoomAlreadyEmptyKeepsItsClock() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).emptyAgo("7 minutes").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");
        Instant before = emptySince(roomId);

        recovery.recover();

        assertThat(emptySince(roomId)).isEqualTo(before);
    }

    // A reservation already held keeps its own deadline: recovery does not extend it.
    @Test
    void reservationsAlreadyHeldKeepTheirDeadline() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "5 seconds");

        recovery.recover();

        Instant deadline = ((Timestamp) memberRow(roomId, host).get("reconnect_deadline_at")).toInstant();
        assertThat(deadline).isCloseTo(Instant.now().plusSeconds(5), within(3, ChronoUnit.SECONDS));
    }

    @Test
    void aRoomThatEndedIsLeftAlone() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(roomId, host, "LEFT", null);

        recovery.recover();

        assertThat(emptySince(roomId)).isNull();
        assertThat(memberRow(roomId, host)).containsEntry("status", "LEFT");
    }

    // Nothing was connected, so nothing is changed and nothing is reported.
    @Test
    void whenNothingWasConnectedThereIsNothingToDo() {
        assertThat(recovery.recover()).isZero();
    }

    // Nobody is connected after a restart, so nobody holds the remote: a playback that was running stops where it had got to.
    @Test
    void aPlaybackThatWasRunningStopsWhereItHadGotTo() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PLAYING", 5_000, 3, "10 seconds").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID pausedRoom = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PAUSED", 7_000, 2, "10 seconds").insert();

        recovery.recover();

        Map<String, Object> row = jdbc.sql("SELECT status, position_ms, version FROM room_playback_states WHERE room_id = :id").param("id", roomId).query().singleRow();
        assertThat(row).containsEntry("status", "PAUSED").containsEntry("version", 4L);
        assertThat((Long) row.get("position_ms")).isBetween(14_500L, 17_000L);
        // What was already paused is not touched.
        assertThat(jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", pausedRoom).query(Long.class).single()).isEqualTo(2L);
    }

    // A position stored before the limit on SEEK existed must not stop the application from starting: the addition used to overflow the column.
    @Test
    void aPlaybackWithAnOutOfRangePositionStillRecovers() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PLAYING", Long.MAX_VALUE - 5, 3, "10 seconds").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThat(recovery.recover()).isEqualTo(1);

        Map<String, Object> row = jdbc.sql("SELECT status, position_ms FROM room_playback_states WHERE room_id = :id").param("id", roomId).query().singleRow();
        assertThat(row).containsEntry("status", "PAUSED");
        assertThat((Long) row.get("position_ms")).isEqualTo(PlaybackState.MAX_POSITION_MS);
    }

    // The recovery is a repair, not a condition for starting: if it fails, the application still starts and says so in the log.
    @Test
    void aFailureOfTheRecoveryDoesNotStopTheApplication() {
        StartupRecovery broken = new StartupRecovery(jdbc, RoomPolicy.standard(), transactionManager) {
            @Override
            public int recover() {
                throw new IllegalStateException("boom");
            }
        };

        assertThatCode(broken::afterSingletonsInstantiated).doesNotThrowAnyException();
    }

}
