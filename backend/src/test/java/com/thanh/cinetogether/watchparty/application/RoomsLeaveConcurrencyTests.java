package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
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
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;

// Leaving at the same moment (docs/design/watch-party.md §7.2: "leave, reconnect, transfer, and expiry race: the room lock
// serializes them"). The lock lines the leaves up, so each one decides on the room as the one before it left it.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsLeaveConcurrencyTests {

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

    // joinedMinutesAgo orders the members: the one who joined earlier is the first successor.
    private void insertConnectedMember(UUID roomId, UUID userId, int joinedMinutesAgo) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (gen_random_uuid(), :room, :user, 'CONNECTED', now() - make_interval(mins => :ago), now(), "
                + "gen_random_uuid())").param("room", roomId).param("user", userId).param("ago", joinedMinutesAgo).update();
    }

    private String membershipStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).single();
    }

    // Each user in the list calls Leave once, all released together. Each result is a LeaveResult or the exception thrown.
    private List<Object> leaveAllAtOnce(List<UUID> users, UUID roomId) throws Exception {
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
                        return rooms.leave(user, roomId);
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

    // The Host and the only other connected member leave together. Whoever goes first, the second to go is the last one out:
    // exactly one of them ends the room. Without the lock both would see the other still connected, and the room would stay
    // active, with a Host who has already left and nobody in it.
    @Test
    void theHostAndTheLastConnectedMemberLeavingTogetherEndTheRoomOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = insertUser();
            UUID member = insertUser();
            UUID roomId = insertRoom(host);
            insertConnectedMember(roomId, host, 60);
            insertConnectedMember(roomId, member, 30);

            List<Object> results = leaveAllAtOnce(List.of(host, member), roomId);

            assertThat(results).as("both answered, round %d", round).allMatch(LeaveResult.class::isInstance);
            assertThat(results.stream().map(result -> ((LeaveResult) result).outcome())
                    .filter(outcome -> outcome == LeaveResult.Outcome.ROOM_ENDED)).as("rooms ended, round %d", round).hasSize(1);
            assertThat(jdbc.sql("SELECT status || ' ' || end_reason FROM watch_rooms WHERE id = :id").param("id", roomId)
                    .query(String.class).single()).as("room, round %d", round).isEqualTo("ENDED LAST_MEMBER_LEFT");
            assertThat(membershipStatus(roomId, host)).isEqualTo("LEFT");
            assertThat(membershipStatus(roomId, member)).isEqualTo("LEFT");
        }
    }

    // The same user leaving several times at once: one leave works, the others find no seat left to give up.
    @Test
    void theSameMemberLeavingSeveralTimesAtOnceLeavesOnce() throws Exception {
        int calls = 6;
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = insertUser();
            UUID member = insertUser();
            UUID roomId = insertRoom(host);
            insertConnectedMember(roomId, host, 60);
            insertConnectedMember(roomId, member, 30);

            List<Object> results = leaveAllAtOnce(Collections.nCopies(calls, member), roomId);

            assertThat(results.stream().filter(LeaveResult.class::isInstance)).as("left, round %d", round).hasSize(1);
            assertThat(results.stream().filter(MembershipRequiredException.class::isInstance)).as("refused, round %d", round)
                    .hasSize(calls - 1);
            assertThat(membershipStatus(roomId, member)).isEqualTo("LEFT");
            assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId)
                    .query(UUID.class).single()).as("the Host did not change, round %d", round).isEqualTo(host);
        }
    }

}
