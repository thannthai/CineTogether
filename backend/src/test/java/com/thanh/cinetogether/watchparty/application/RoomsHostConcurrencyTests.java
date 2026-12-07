package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;

// Host operations at the same moment (docs/design/watch-party.md §5.3 and §7.2: "concurrent Host transfers: commit only one valid
// ownership transition"). The room lock lines them up, so each one checks the Host as the one before it left it.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsHostConcurrencyTests {

    private static final int ROUNDS = 10;

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    private UUID insertRoom(UUID hostUserId) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at) "
                + "VALUES (:id, :code, 'PRIVATE', :host, 'ACTIVE', now(), now() + interval '3 hours')")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).update();
        return roomId;
    }

    private UUID insertConnectedMember(UUID roomId, UUID userId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (:id, :room, :user, 'CONNECTED', now() - interval '30 minutes', now(), gen_random_uuid())")
                .param("id", id).param("room", roomId).param("user", userId).update();
        return id;
    }

    private UUID hostOf(UUID roomId) {
        return jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class).single();
    }

    private String membershipStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).single();
    }

    // Runs all the tasks together, released at the same moment. Each result is the value returned or the exception thrown.
    private List<Object> runAllAtOnce(List<Callable<Object>> tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return task.call();
                    } catch (RuntimeException e) {
                        return e;
                    }
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    // The Host hands the room over to two different members at once. After the first transfer the caller is no longer the Host, so
    // the second finds them a plain member: exactly one transfer commits. Without the lock both would see the old Host.
    @Test
    void twoTransfersAtOnceCommitOnlyOne() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = insertUser();
            UUID roomId = insertRoom(host);
            insertConnectedMember(roomId, host);
            UUID first = insertUser();
            UUID second = insertUser();
            UUID firstMembership = insertConnectedMember(roomId, first);
            UUID secondMembership = insertConnectedMember(roomId, second);

            List<Object> results = runAllAtOnce(List.of(
                    () -> rooms.transferHost(host, roomId, firstMembership),
                    () -> rooms.transferHost(host, roomId, secondMembership)));

            assertThat(results.stream().filter(TransferResult.class::isInstance)).as("transfers, round %d", round).hasSize(1);
            assertThat(results.stream().filter(HostOnlyException.class::isInstance)).as("refused, round %d", round).hasSize(1);
            TransferResult winner = (TransferResult) results.stream().filter(TransferResult.class::isInstance).findFirst().orElseThrow();
            assertThat(hostOf(roomId)).as("the Host is the winner's target, round %d", round).isEqualTo(winner.hostUserId());
        }
    }

    // The Host hands the room to a member while removing that same member. Whichever goes first, the Host must never end up being a
    // removed member: either the transfer wins (and the kick is refused, the caller no longer being the Host) or the kick wins (and the
    // target is no longer connected, so the transfer is refused). Without the lock both succeed and the room's Host is a removed member.
    @Test
    void aTransferAndARemovalOfTheSameMemberNeverLeaveARemovedHost() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = insertUser();
            UUID roomId = insertRoom(host);
            insertConnectedMember(roomId, host);
            UUID target = insertUser();
            UUID targetMembership = insertConnectedMember(roomId, target);

            runAllAtOnce(List.of(
                    () -> rooms.transferHost(host, roomId, targetMembership),
                    () -> {
                        rooms.kick(host, roomId, targetMembership);
                        return "kicked";
                    }));

            UUID hostNow = hostOf(roomId);
            assertThat(membershipStatus(roomId, hostNow)).as("the Host is connected, round %d", round).isEqualTo("CONNECTED");
        }
    }

}
