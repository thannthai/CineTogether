package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.Concurrently;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;

// Chat against the operations that take a member or the room away (watch-party.md §7.2, §7.4: "chat acceptance" is a locked operation).
// The room lock gives a clear order: a message is stored by a transaction that holds the lock and takes its time after getting it, so a
// message stored before the room ended (or the member was removed) carries an earlier time than that change, and none comes after it.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomChatConcurrencyTests {

    private static final int ROUNDS = 10;
    private static final int GUESTS = 5;
    private static final int MESSAGES_EACH = 6;

    @Autowired
    private Rooms rooms;

    @Autowired
    private RoomChat chat;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    private static void pause() throws InterruptedException {
        Thread.sleep(ThreadLocalRandom.current().nextInt(0, 6));
    }

    // Whatever each message sent turned out to be: the message, or the exception that refused it.
    private static Callable<Object> sending(RoomChat chat, UUID user, UUID roomId, UUID connection, int count) {
        return () -> {
            List<Object> outcomes = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                try {
                    outcomes.add(chat.send(user, roomId, connection, "message " + i));
                } catch (RuntimeException e) {
                    outcomes.add(e);
                }
            }
            return outcomes;
        };
    }

    @SuppressWarnings("unchecked")
    private static List<Object> outcomesOf(List<Object> results, int from, int to) {
        List<Object> all = new ArrayList<>();
        for (int i = from; i < to; i++) {
            all.addAll((List<Object>) results.get(i));
        }
        return all;
    }

    @Test
    void messagesAndTheEndOfTheRoomLineUpSoNoMessageIsStoredAfterTheEnd() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.connectedMember(roomId, host, UUID.randomUUID());
            List<Callable<Object>> tasks = new ArrayList<>();
            for (int i = 0; i < GUESTS; i++) {
                UUID guest = fixtures.user("Guest" + i);
                UUID connection = UUID.randomUUID();
                fixtures.connectedMember(roomId, guest, connection);
                tasks.add(sending(chat, guest, roomId, connection, MESSAGES_EACH));
            }
            tasks.add(() -> {
                pause();
                rooms.end(host, roomId);
                return "ended";
            });

            List<Object> results = Concurrently.runAllAtOnce(tasks);

            List<Object> outcomes = outcomesOf(results, 0, GUESTS);
            long accepted = outcomes.stream().filter(ChatMessage.class::isInstance).count();
            assertThat(outcomes).as("a message is stored or refused because the room ended, nothing else, round %d", round)
                    .allMatch(outcome -> outcome instanceof ChatMessage || outcome instanceof RoomEndedException);
            assertThat(count("SELECT count(*) FROM room_chat_messages WHERE room_id = :id", roomId))
                    .as("every message told as accepted is stored, and only those, round %d", round).isEqualTo((int) accepted);
            assertThat(count("SELECT count(*) FROM room_chat_messages m JOIN watch_rooms r ON r.id = m.room_id "
                    + "WHERE m.room_id = :id AND m.created_at > r.ended_at", roomId))
                    .as("messages stored after the room ended, round %d", round).isZero();
        }
    }

    @Test
    void aMemberRemovedWhileTalkingSaysNothingMoreAfterTheRemoval() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.connectedMember(roomId, host, UUID.randomUUID());
            UUID guest = fixtures.user("Lan");
            UUID connection = UUID.randomUUID();
            UUID guestMembership = fixtures.connectedMember(roomId, guest, connection);
            List<Callable<Object>> tasks = new ArrayList<>();
            tasks.add(sending(chat, guest, roomId, connection, MESSAGES_EACH));
            tasks.add(() -> {
                pause();
                rooms.kick(host, roomId, guestMembership);
                return "kicked";
            });

            List<Object> results = Concurrently.runAllAtOnce(tasks);

            List<Object> outcomes = outcomesOf(results, 0, 1);
            long accepted = outcomes.stream().filter(ChatMessage.class::isInstance).count();
            assertThat(outcomes).as("stored, or refused because the member is gone, round %d", round)
                    .allMatch(outcome -> outcome instanceof ChatMessage || outcome instanceof MembershipRequiredException);
            assertThat(count("SELECT count(*) FROM room_chat_messages WHERE room_id = :id", roomId)).isEqualTo((int) accepted);
            assertThat(count("SELECT count(*) FROM room_chat_messages m JOIN room_memberships s ON s.room_id = m.room_id "
                    + "AND s.user_id = m.sender_user_id WHERE m.room_id = :id AND m.created_at > s.status_changed_at", roomId))
                    .as("messages stored after the removal, round %d", round).isZero();
        }
    }

    private int count(String sql, UUID roomId) {
        return jdbc.sql(sql).param("id", roomId).query(Integer.class).single();
    }

}
