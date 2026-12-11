package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// Mapping of room_chat_messages (docs/design/database.md §3.5).
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomChatMessagesTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");

    @Autowired
    private RoomChatMessages messages;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;
    private UUID roomId;
    private UUID sender;

    @BeforeEach
    void aRoomAndASender() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
        sender = fixtures.user("Minh");
        roomId = fixtures.room("PRIVATE", sender).insert();
    }

    @Test
    void aMessageIsSavedWithItsTimeAndAGeneratedId() {
        RoomChatMessage saved = messages.saveAndFlush(RoomChatMessage.create(roomId, sender, "Xin chào", NOW));

        assertThat(saved.getId()).isNotNull();
        assertThat(jdbc.sql("SELECT content FROM room_chat_messages WHERE id = :id").param("id", saved.getId()).query(String.class).single())
                .isEqualTo("Xin chào");
        assertThat(jdbc.sql("SELECT created_at FROM room_chat_messages WHERE id = :id").param("id", saved.getId())
                .query(java.time.OffsetDateTime.class).single().toInstant()).isEqualTo(NOW);
    }

    // The last guard: the rule in code refuses these first, but the table must refuse them too (database.md §3.5).
    @Test
    void theDatabaseRefusesABlankMessage() {
        assertThatThrownBy(() -> messages.saveAndFlush(RoomChatMessage.create(roomId, sender, "  \n ", NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theNewestMessagesComeFirstAndOnlyAsManyAsAsked() {
        for (int i = 1; i <= 5; i++) {
            messages.saveAndFlush(RoomChatMessage.create(roomId, sender, "m" + i, NOW.plusSeconds(i)));
        }

        List<RoomChatMessage> newest = messages.findByRoomIdOrderByCreatedAtDescIdDesc(roomId, Limit.of(3));

        assertThat(newest).extracting(RoomChatMessage::getContent).containsExactly("m5", "m4", "m3");
    }

    // Messages sent in the same instant keep the order they were stored in.
    @Test
    void messagesOfTheSameInstantAreOrderedById() {
        for (int i = 1; i <= 3; i++) {
            messages.saveAndFlush(RoomChatMessage.create(roomId, sender, "m" + i, NOW));
        }

        assertThat(messages.findByRoomIdOrderByCreatedAtDescIdDesc(roomId, Limit.of(10))).extracting(RoomChatMessage::getContent)
                .containsExactly("m3", "m2", "m1");
    }

    @Test
    void onlyTheMessagesOfTheRoomAskedForAreReturned() {
        UUID otherRoom = fixtures.room("PRIVATE", sender).insert();
        messages.saveAndFlush(RoomChatMessage.create(otherRoom, sender, "elsewhere", NOW));
        messages.saveAndFlush(RoomChatMessage.create(roomId, sender, "here", NOW));

        assertThat(messages.findByRoomIdOrderByCreatedAtDescIdDesc(roomId, Limit.of(10))).extracting(RoomChatMessage::getContent)
                .containsExactly("here");
    }

}
