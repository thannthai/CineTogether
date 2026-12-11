package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.InvalidPagingException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// The recent messages of a room (FR-CHAT-02 to FR-CHAT-04): for anybody who holds a seat, oldest first, as the room's frame sees the room.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomChatRecentTests {

    @Autowired
    private RoomChat chat;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    // Stored with SQL, so each test states exactly what the room holds. {@code ago} is how long ago it was said ("5 minutes").
    private void said(UUID roomId, UUID sender, String content, String ago) {
        jdbc.sql("INSERT INTO room_chat_messages (room_id, sender_user_id, content, created_at) "
                + "VALUES (:room, :sender, :content, now() - CAST(:ago AS interval))")
                .param("room", roomId).param("sender", sender).param("content", content).param("ago", ago).update();
    }

    private UUID roomWithAConnectedHost(UUID host) {
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        return roomId;
    }

    @Test
    void theMessagesComeInTheOrderTheyWereSaid() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        said(roomId, host, "third", "1 minute");
        said(roomId, host, "first", "3 minutes");
        said(roomId, host, "second", "2 minutes");

        List<ChatMessage> recent = chat.recent(host, roomId, 50);

        assertThat(recent).extracting(ChatMessage::content).containsExactly("first", "second", "third");
    }

    @Test
    void aMessageCarriesTheSenderAndTheirName() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        said(roomId, host, "hi", "1 minute");

        ChatMessage message = chat.recent(host, roomId, 50).getFirst();

        assertThat(message.id()).isPositive();
        assertThat(message.senderUserId()).isEqualTo(host);
        assertThat(message.senderDisplayName()).isEqualTo("Minh");
        assertThat(message.createdAt()).isNotNull();
    }

    // Only the latest are returned: of 60 messages, the 50 newest, still oldest first.
    @Test
    void onlyTheNewestFiftyAreReturned() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        for (int i = 1; i <= 60; i++) {
            said(roomId, host, "m" + i, (61 - i) + " minutes");
        }

        List<ChatMessage> recent = chat.recent(host, roomId, 50);

        assertThat(recent).hasSize(50);
        assertThat(recent.getFirst().content()).isEqualTo("m11");
        assertThat(recent.getLast().content()).isEqualTo("m60");
    }

    @Test
    void aSmallerLimitIsHonoured() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        said(roomId, host, "old", "3 minutes");
        said(roomId, host, "mid", "2 minutes");
        said(roomId, host, "new", "1 minute");

        assertThat(chat.recent(host, roomId, 2)).extracting(ChatMessage::content).containsExactly("mid", "new");
    }

    @Test
    void aLimitOutOfRangeIsRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);

        assertThatThrownBy(() -> chat.recent(host, roomId, 51)).isInstanceOf(InvalidPagingException.class);
        assertThatThrownBy(() -> chat.recent(host, roomId, 0)).isInstanceOf(InvalidPagingException.class);
    }

    @Test
    void aRoomWithoutMessagesGivesAnEmptyList() {
        UUID host = fixtures.user("Minh");

        assertThat(chat.recent(host, roomWithAConnectedHost(host), 50)).isEmpty();
    }

    // The name is the sender's name today, not the one at the time: history stays readable after a rename or after the sender left.
    @Test
    void theNameIsTheSendersCurrentName() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "LEFT", null);
        said(roomId, guest, "bye", "2 minutes");
        jdbc.sql("UPDATE app_users SET display_name = 'Lan Anh' WHERE id = :id").param("id", guest).update();

        assertThat(chat.recent(host, roomId, 50).getFirst().senderDisplayName()).isEqualTo("Lan Anh");
    }

    // FR-CHAT-03: a member who is coming back has a reserved seat and no connection yet, and reads the history before connecting.
    @Test
    void aMemberWithAReservedSeatMayRead() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");
        said(roomId, host, "hi", "1 minute");

        assertThat(chat.recent(guest, roomId, 50)).hasSize(1);
    }

    @Test
    void whoHoldsNoSeatMayNotRead() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        said(roomId, host, "secret", "1 minute");
        UUID stranger = fixtures.user("Ana");
        UUID left = fixtures.user("Lan");
        fixtures.member(roomId, left, "LEFT", null);
        UUID removed = fixtures.user("Bo");
        fixtures.member(roomId, removed, "REMOVED", null);
        UUID ranOut = fixtures.user("Cu");
        fixtures.member(roomId, ranOut, "DISCONNECTED", "-1 second");

        for (UUID user : List.of(stranger, left, removed, ranOut)) {
            assertThatThrownBy(() -> chat.recent(user, roomId, 50)).isInstanceOf(MembershipRequiredException.class);
        }
    }

    // FR-CHAT-04: once the room has ended its chat is closed, even to those who were in it.
    @Test
    void anEndedRoomHasNoAccessibleChat() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        said(roomId, host, "hi", "1 minute");

        assertThatThrownBy(() -> chat.recent(host, roomId, 50)).isInstanceOf(RoomEndedException.class);
    }

    // The deadline has passed but nobody has swept the room yet: it is still ended at this request, not served.
    @Test
    void aRoomPastItsDeadlineHasNoAccessibleChat() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        said(roomId, host, "hi", "1 minute");

        assertThatThrownBy(() -> chat.recent(host, roomId, 50)).isInstanceOf(RoomEndedException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> chat.recent(UUID.randomUUID(), UUID.randomUUID(), 50)).isInstanceOf(RoomNotFoundException.class);
    }

    @Test
    void theMessagesOfAnotherRoomAreNeverReturned() {
        UUID host = fixtures.user("Minh");
        UUID roomId = roomWithAConnectedHost(host);
        UUID other = fixtures.room("PRIVATE", host).insert();
        said(other, host, "elsewhere", "1 minute");
        said(roomId, host, "here", "1 minute");

        assertThat(chat.recent(host, roomId, 50)).extracting(ChatMessage::content).containsExactly("here");
    }

}
