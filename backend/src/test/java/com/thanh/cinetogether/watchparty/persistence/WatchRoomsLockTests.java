package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// The room-row lock (docs/design/database.md §5.1): every operation on a room locks it first, so they run one at a time.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class WatchRoomsLockTests {

    @Autowired
    private WatchRooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID insertRoom() {
        UUID userId = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", userId).update();
        UUID roomId = UUID.randomUUID();
        rooms.saveAndFlush(WatchRoom.create(roomId, InviteCodes.secure().next(), Visibility.PRIVATE, userId,
                Instant.now(), RoomPolicy.standard()));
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
    void aSecondTransactionWaitsForTheRoomLockUntilTheFirstOneCommits() throws Exception {
        UUID roomId = insertRoom();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch firstHoldsTheLock = new CountDownLatch(1);
        CountDownLatch firstMayFinish = new CountDownLatch(1);
        AtomicBoolean firstIsFinishing = new AtomicBoolean();
        AtomicBoolean secondGotTheLockWhileFirstStillHeldIt = new AtomicBoolean();
        try {
            Future<?> first = executor.submit(() -> transaction.executeWithoutResult(status -> {
                rooms.findByIdForUpdate(roomId);
                firstHoldsTheLock.countDown();
                await(firstMayFinish);
                firstIsFinishing.set(true);
            }));
            await(firstHoldsTheLock);

            Future<?> second = executor.submit(() -> transaction.executeWithoutResult(status -> {
                rooms.findByIdForUpdate(roomId);
                secondGotTheLockWhileFirstStillHeldIt.set(!firstIsFinishing.get());
            }));

            // Give the second transaction time to get the lock if it could: with a real lock it is still waiting.
            Thread.sleep(500);
            assertThat(second.isDone()).as("the second transaction must wait for the lock").isFalse();

            firstMayFinish.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertThat(secondGotTheLockWhileFirstStillHeldIt.get()).isFalse();
        } finally {
            firstMayFinish.countDown();
            executor.shutdownNow();
        }
    }

    // Rooms are independent: holding one room's lock does not slow another room down.
    @Test
    void aLockOnOneRoomDoesNotBlockAnotherRoom() throws Exception {
        UUID busyRoom = insertRoom();
        UUID otherRoom = insertRoom();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch firstHoldsTheLock = new CountDownLatch(1);
        CountDownLatch firstMayFinish = new CountDownLatch(1);
        try {
            executor.submit(() -> transaction.executeWithoutResult(status -> {
                rooms.findByIdForUpdate(busyRoom);
                firstHoldsTheLock.countDown();
                await(firstMayFinish);
            }));
            await(firstHoldsTheLock);

            Future<?> second = executor.submit(() -> transaction.executeWithoutResult(status ->
                    rooms.findByIdForUpdate(otherRoom)));

            second.get(5, TimeUnit.SECONDS);
        } finally {
            firstMayFinish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void lockingARoomThatDoesNotExistFindsNothing() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        Boolean found = transaction.execute(status -> rooms.findByIdForUpdate(UUID.randomUUID()).isPresent());

        assertThat(found).isFalse();
    }

}
