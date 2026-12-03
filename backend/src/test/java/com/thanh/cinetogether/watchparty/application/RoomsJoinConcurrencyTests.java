package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomFullException;

// Joining at the same moment (docs/design/watch-party.md §7.2: "concurrent joins for the final slot: only one succeeds"). The
// room lock lines the joins up, so each one counts the slots after the one before it has taken its own.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsJoinConcurrencyTests {

    private static final int USERS = 8;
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

    private void insertMember(UUID roomId, UUID userId, String status, String deadline) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id, "
                + "reconnect_deadline_at) VALUES (gen_random_uuid(), :room, :user, :status, now() - interval '2 hours', "
                + "now() - interval '2 hours', CASE WHEN :status = 'CONNECTED' THEN gen_random_uuid() END, "
                + "CASE WHEN CAST(:deadline AS text) IS NULL THEN NULL ELSE now() + CAST(:deadline AS interval) END)")
                .param("room", roomId).param("user", userId).param("status", status).param("deadline", deadline).update();
    }

    // An active room with the Host connected, three more connected members and one reservation: five slots of six are taken.
    private UUID roomWithOneFreeSlot(String inviteCode) {
        UUID host = insertUser();
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at) "
                + "VALUES (:id, :code, 'PRIVATE', :host, 'ACTIVE', now(), now() + interval '3 hours')")
                .param("id", roomId).param("code", inviteCode).param("host", host).update();
        insertMember(roomId, host, "CONNECTED", null);
        for (int i = 0; i < 3; i++) {
            insertMember(roomId, insertUser(), "CONNECTED", null);
        }
        insertMember(roomId, insertUser(), "DISCONNECTED", "20 seconds");
        return roomId;
    }

    private int occupiedSlots(UUID roomId) {
        return jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND (status = 'CONNECTED' "
                + "OR (status = 'DISCONNECTED' AND reconnect_deadline_at > now()))").param("room", roomId)
                .query(Integer.class).single();
    }

    // Every user calls Join once, all released together. Each result is a JoinedRoom or the exception thrown.
    private List<Object> joinAllAtOnce(List<UUID> users, String inviteCode) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(users.size());
        CountDownLatch ready = new CountDownLatch(users.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (UUID user : users) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return rooms.join(user, inviteCode);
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

    // One race is easy to miss, so it is repeated with a fresh room each round.
    @Test
    void ofManyUsersJoiningTogetherExactlyOneGetsTheLastSlot() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String code = InviteCodes.secure().next();
            UUID roomId = roomWithOneFreeSlot(code);
            List<UUID> users = new ArrayList<>();
            for (int i = 0; i < USERS; i++) {
                users.add(insertUser());
            }

            List<Object> results = joinAllAtOnce(users, code);

            assertThat(results.stream().filter(JoinedRoom.class::isInstance)).as("joined, round %d", round).hasSize(1);
            assertThat(results.stream().filter(RoomFullException.class::isInstance)).as("refused, round %d", round)
                    .hasSize(USERS - 1);
            assertThat(occupiedSlots(roomId)).as("slots taken, round %d", round).isEqualTo(6);
        }
    }

    // The same user joining several times at once must end with one membership and no error.
    @Test
    void theSameUserJoiningSeveralTimesAtOnceEndsWithOneMembership() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String code = InviteCodes.secure().next();
            UUID roomId = roomWithOneFreeSlot(code);
            UUID user = insertUser();

            List<Object> results = joinAllAtOnce(java.util.Collections.nCopies(USERS, user), code);

            assertThat(results).as("every call answered, round %d", round).allMatch(JoinedRoom.class::isInstance);
            assertThat(results.stream().map(result -> ((JoinedRoom) result).membershipId()).distinct())
                    .as("one membership, round %d", round).hasSize(1);
            assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user")
                    .param("room", roomId).param("user", user).query(Integer.class).single()).isEqualTo(1);
        }
    }

}
