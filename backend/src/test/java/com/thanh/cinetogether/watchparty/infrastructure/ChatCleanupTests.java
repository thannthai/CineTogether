package com.thanh.cinetogether.watchparty.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// The chat is temporary (BR-CHAT-02, FR-CHAT-05): once a room has ended its messages are deleted.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ChatCleanupTests {

    @Autowired
    private ChatCleanup cleanup;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    private void said(UUID roomId, UUID sender, String text) {
        jdbc.sql("INSERT INTO room_chat_messages (room_id, sender_user_id, content) VALUES (:room, :sender, :text)")
                .param("room", roomId).param("sender", sender).param("text", text).update();
    }

    private int messagesOf(UUID roomId) {
        return jdbc.sql("SELECT count(*) FROM room_chat_messages WHERE room_id = :id").param("id", roomId).query(Integer.class).single();
    }

    @Test
    void theMessagesOfEndedRoomsAreDeletedAndTheOthersStay() {
        UUID host = fixtures.user("Minh");
        UUID ended = fixtures.room("PRIVATE", host).ended().insert();
        UUID anotherEnded = fixtures.room("PUBLIC", host).ended().insert();
        UUID active = fixtures.room("PRIVATE", host).insert();
        said(ended, host, "one");
        said(ended, host, "two");
        said(anotherEnded, host, "three");
        said(active, host, "kept");

        int deleted = cleanup.deleteChatOfEndedRooms();

        assertThat(deleted).isEqualTo(3);
        assertThat(messagesOf(ended)).isZero();
        assertThat(messagesOf(anotherEnded)).isZero();
        assertThat(messagesOf(active)).isEqualTo(1);
    }

    // A room past its deadline is still ACTIVE until something ends it (the sweeper, or a request): its chat goes after that, not before.
    @Test
    void theChatOfARoomPastItsDeadlineStaysUntilTheRoomIsEnded() {
        UUID host = fixtures.user("Minh");
        UUID room = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        said(room, host, "still here");

        assertThat(cleanup.deleteChatOfEndedRooms()).isZero();
        assertThat(messagesOf(room)).isEqualTo(1);
    }

    @Test
    void aSecondRunFindsNothingMoreToDelete() {
        UUID host = fixtures.user("Minh");
        UUID ended = fixtures.room("PRIVATE", host).ended().insert();
        said(ended, host, "one");

        cleanup.deleteChatOfEndedRooms();

        assertThat(cleanup.deleteChatOfEndedRooms()).isZero();
    }

}
