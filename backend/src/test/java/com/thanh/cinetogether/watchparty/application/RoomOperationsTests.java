package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.application.RoomOutcome.Done;
import com.thanh.cinetogether.watchparty.application.RoomOutcome.Ended;
import com.thanh.cinetogether.watchparty.application.RoomOutcome.NotFound;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;
import com.thanh.cinetogether.watchparty.persistence.WatchRoom;
import com.thanh.cinetogether.watchparty.persistence.WatchRooms;

// The frame every change to an existing room goes through (docs/design/watch-party.md §7.4).
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomOperationsTests {

    @Autowired
    private RoomOperations operations;

    @Autowired
    private WatchRooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertActiveRoom() {
        UUID userId = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", userId).update();
        UUID roomId = UUID.randomUUID();
        rooms.saveAndFlush(WatchRoom.create(roomId, InviteCodes.secure().next(), Visibility.PRIVATE, userId,
                Instant.now(), RoomPolicy.standard()));
        return roomId;
    }

    private UUID insertEndedRoom(String endReason) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, "
                + "ended_at, end_reason) VALUES (:id, :code, 'PRIVATE', NULL, 'ENDED', now(), now() + interval '4 hours', "
                + "now(), :reason)").param("id", roomId).param("code", InviteCodes.secure().next())
                .param("reason", endReason).update();
        return roomId;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aRoomThatDoesNotExistIsNotFoundAndTheActionDoesNotRun() {
        AtomicInteger runs = new AtomicInteger();

        RoomOutcome<String> outcome = operations.run(UUID.randomUUID(), (room, now) -> {
            runs.incrementAndGet();
            return "done";
        });

        assertThat(outcome).isInstanceOf(NotFound.class);
        assertThat(runs).hasValue(0);
    }

    @Test
    void anEndedRoomIsRefusedWithItsReasonAndTheActionDoesNotRun() {
        UUID roomId = insertEndedRoom("HOST_ENDED");
        AtomicInteger runs = new AtomicInteger();

        RoomOutcome<String> outcome = operations.run(roomId, (room, now) -> {
            runs.incrementAndGet();
            return "done";
        });

        assertThat(outcome).isEqualTo(new Ended<String>(EndReason.HOST_ENDED));
        assertThat(runs).hasValue(0);
    }

    @Test
    void anActiveRoomRunsTheActionAndReturnsWhatItReturned() {
        UUID roomId = insertActiveRoom();

        RoomOutcome<String> outcome = operations.run(roomId, (room, now) -> "result for " + room.getId());

        assertThat(outcome).isEqualTo(new Done<>("result for " + roomId));
    }

    @Test
    void theActionGetsTheCurrentTimeFromTheClock() {
        UUID roomId = insertActiveRoom();
        Instant before = Instant.now();

        RoomOutcome<Instant> outcome = operations.run(roomId, (room, now) -> now);

        Instant after = Instant.now();
        assertThat(((Done<Instant>) outcome).value()).isBetween(before, after);
    }

    // The room stays locked while the action runs, so a second operation on the same room waits for the first one.
    @Test
    void aSecondOperationOnTheSameRoomWaitsForTheFirstToFinish() throws Exception {
        UUID roomId = insertActiveRoom();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch firstIsRunning = new CountDownLatch(1);
        CountDownLatch firstMayFinish = new CountDownLatch(1);
        AtomicBoolean firstFinished = new AtomicBoolean();
        AtomicBoolean secondRanBeforeFirstFinished = new AtomicBoolean();
        try {
            Future<RoomOutcome<String>> first = executor.submit(() -> operations.run(roomId, (room, now) -> {
                firstIsRunning.countDown();
                await(firstMayFinish);
                firstFinished.set(true);
                return "first";
            }));
            await(firstIsRunning);

            Future<RoomOutcome<String>> second = executor.submit(() -> operations.run(roomId, (room, now) -> {
                secondRanBeforeFirstFinished.set(!firstFinished.get());
                return "second";
            }));

            Thread.sleep(500);
            assertThat(second.isDone()).as("the second operation must wait for the room lock").isFalse();

            firstMayFinish.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(new Done<>("first"));
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(new Done<>("second"));
            assertThat(secondRanBeforeFirstFinished.get()).isFalse();
        } finally {
            firstMayFinish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void anExceptionFromTheActionIsPassedOnAndTheLockIsReleased() {
        UUID roomId = insertActiveRoom();

        assertThatThrownBy(() -> operations.run(roomId, (room, now) -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class).hasMessage("boom");

        assertThat(operations.run(roomId, (room, now) -> "again")).isEqualTo(new Done<>("again"));
    }

}
