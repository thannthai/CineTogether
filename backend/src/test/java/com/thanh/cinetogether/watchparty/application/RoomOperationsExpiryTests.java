package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.application.RoomOutcome.Done;
import com.thanh.cinetogether.watchparty.application.RoomOutcome.Ended;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;

// Lazy expiry (docs/design/watch-party.md §7.4): an operation on a room past a deadline ends the room, keeps that, and is refused.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomOperationsExpiryTests {

    @Autowired
    private RoomOperations operations;

    @Autowired
    private JdbcClient jdbc;

    // Times are given in SQL, relative to now: expiresIn is when the maximum lifetime is over, emptyFor how long nobody has been
    // connected (null while someone is).
    private UUID insertRoom(String expiresIn, String emptyFor) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, empty_since) "
                + "VALUES (:id, :code, 'PRIVATE', NULL, 'ACTIVE', now() - interval '5 hours', now() + CAST(:expires AS interval), "
                + "CASE WHEN CAST(:empty AS text) IS NULL THEN NULL ELSE now() - CAST(:empty AS interval) END)")
                .param("id", roomId).param("code", InviteCodes.secure().next())
                .param("expires", expiresIn).param("empty", emptyFor).update();
        return roomId;
    }

    private String column(String column, UUID roomId) {
        return jdbc.sql("SELECT " + column + " FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(String.class).single();
    }

    @Test
    void aRoomPastItsMaximumLifetimeIsEndedRefusedAndTheEndingIsKept() {
        UUID roomId = insertRoom("-1 hour", null);
        AtomicInteger runs = new AtomicInteger();

        RoomOutcome<String> outcome = operations.run(roomId, (room, now) -> {
            runs.incrementAndGet();
            return "done";
        });

        assertThat(outcome).isEqualTo(new Ended<String>(EndReason.MAX_LIFETIME));
        assertThat(runs).hasValue(0);
        // The refusal must not undo the ending: it is in the database.
        assertThat(column("status", roomId)).isEqualTo("ENDED");
        assertThat(column("end_reason", roomId)).isEqualTo("MAX_LIFETIME");
        assertThat(jdbc.sql("SELECT ended_at BETWEEN now() - interval '1 minute' AND now() + interval '1 minute' "
                + "FROM watch_rooms WHERE id = :id").param("id", roomId).query(Boolean.class).single()).isTrue();
    }

    @Test
    void aRoomEmptyForMoreThanFifteenMinutesIsEndedAndRefused() {
        UUID roomId = insertRoom("3 hours", "16 minutes");

        RoomOutcome<String> outcome = operations.run(roomId, (room, now) -> "done");

        assertThat(outcome).isEqualTo(new Ended<String>(EndReason.EMPTY_TIMEOUT));
        assertThat(column("status", roomId)).isEqualTo("ENDED");
        assertThat(column("end_reason", roomId)).isEqualTo("EMPTY_TIMEOUT");
    }

    @Test
    void whenBothDeadlinesHavePassedTheEarlierOneGivesTheReason() {
        // Empty for 30 minutes: the empty deadline passed 15 minutes ago, before the lifetime ended 1 minute ago.
        UUID roomId = insertRoom("-1 minute", "30 minutes");

        assertThat(operations.run(roomId, (room, now) -> "done")).isEqualTo(new Ended<String>(EndReason.EMPTY_TIMEOUT));
    }

    // The first operation wrote ENDED, so the next one finds a room that has already ended, with the same reason.
    @Test
    void aSecondOperationFindsTheRoomAlreadyEndedWithTheSameReason() {
        UUID roomId = insertRoom("-1 hour", null);
        operations.run(roomId, (room, now) -> "first");

        assertThat(operations.run(roomId, (room, now) -> "second")).isEqualTo(new Ended<String>(EndReason.MAX_LIFETIME));
    }

    @Test
    void aRoomWithinBothDeadlinesRunsTheActionAndStaysActive() {
        UUID roomId = insertRoom("3 hours", "5 minutes");

        assertThat(operations.run(roomId, (room, now) -> "done")).isEqualTo(new Done<>("done"));
        assertThat(column("status", roomId)).isEqualTo("ACTIVE");
    }

    // empty_since is null while somebody is connected: the empty-room clock is not running, however old the room is.
    @Test
    void aRoomWithSomeoneConnectedIsNotEndedByTheEmptyClock() {
        UUID roomId = insertRoom("3 hours", null);

        assertThat(operations.run(roomId, (room, now) -> "done")).isEqualTo(new Done<>("done"));
        assertThat(column("status", roomId)).isEqualTo("ACTIVE");
    }

}
