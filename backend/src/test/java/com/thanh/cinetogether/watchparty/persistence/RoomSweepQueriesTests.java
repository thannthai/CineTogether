package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// Which rooms the sweeper must look at (watch-party.md §7.4): only ACTIVE rooms that have run out of time in some way.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomSweepQueriesTests {

    private static final Duration EMPTY_TIMEOUT = Duration.ofMinutes(15);

    @Autowired
    private RoomSweepQueries queries;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    private java.util.List<UUID> due() {
        return queries.findDueRoomIds(Instant.now(), EMPTY_TIMEOUT);
    }

    @Test
    void aRoomPastItsMaximumLifetimeIsDue() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).expiresIn("-1 second").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThat(due()).containsExactly(roomId);
    }

    @Test
    void aRoomEmptyForLongerThanTheEmptyTimeoutIsDue() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).emptyAgo("16 minutes").insert();

        assertThat(due()).containsExactly(roomId);
    }

    @Test
    void aReservationThatRanOutMakesItsRoomDue() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        fixtures.member(roomId, fixtures.user("Lan"), "DISCONNECTED", "-1 second");

        assertThat(due()).containsExactly(roomId);
    }

    @Test
    void aRoomWithNothingToDoIsNotDue() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        fixtures.member(roomId, fixtures.user("Lan"), "DISCONNECTED", "20 seconds");
        UUID empty = fixtures.room("PRIVATE", host).emptyAgo("5 minutes").insert();
        fixtures.member(empty, fixtures.user("Ana"), "DISCONNECTED", "20 seconds");

        assertThat(due()).isEmpty();
    }

    // The deadline itself counts as passed, like RoomPolicy.expiredReason.
    @Test
    void aDeadlineReachedExactlyIsDue() {
        UUID host = fixtures.user("Minh");
        Instant now = Instant.now();
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        jdbc.sql("UPDATE watch_rooms SET expires_at = :at WHERE id = :id").param("at", java.sql.Timestamp.from(now)).param("id", roomId).update();

        assertThat(queries.findDueRoomIds(now, EMPTY_TIMEOUT)).containsExactly(roomId);
        assertThat(queries.findDueRoomIds(now.minusMillis(1), EMPTY_TIMEOUT)).isEmpty();
    }

    // An ended room keeps the rows it had (members are never touched when a room ends); picking it again and again would be endless work.
    @Test
    void anEndedRoomIsNeverDueEvenWithLeftoverMembers() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().createdAgo("5 hours").expiresIn("-1 hour").emptyAgo("2 hours").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "-1 minute");

        assertThat(due()).isEmpty();
    }

    @Test
    void aRoomWithSeveralReasonsIsListedOnce() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).createdAgo("1 hour").expiresIn("-1 second").emptyAgo("20 minutes").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "-1 second");
        fixtures.member(roomId, fixtures.user("Lan"), "DISCONNECTED", "-1 second");

        assertThat(due()).containsExactly(roomId);
    }

}
