package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.chat.InvalidChatMessageException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.SessionReplacedException;

// Sending a chat message (FR-CHAT-01, FR-CHAT-06, watch-party.md §7.4): a locked operation on the room, open to every connected member over
// their current connection, and told to the room only after it has committed.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomChatSendTests {

    @Autowired
    private RoomChat chat;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    private int storedMessages(UUID roomId) {
        return jdbc.sql("SELECT count(*) FROM room_chat_messages WHERE room_id = :id").param("id", roomId).query(Integer.class).single();
    }

    private long playbackVersion(UUID roomId) {
        return jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", roomId).query(Long.class).single();
    }

    @Test
    void aConnectedMemberSendsAMessageAndItIsStoredAndTold() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        ChatMessage sent = chat.send(host, roomId, connection, "  Xin chào!  ");

        assertThat(sent.id()).isPositive();
        assertThat(sent.senderUserId()).isEqualTo(host);
        assertThat(sent.senderDisplayName()).isEqualTo("Minh");
        assertThat(sent.content()).isEqualTo("Xin chào!");
        assertThat(storedMessages(roomId)).isEqualTo(1);
        assertThat(applicationEvents.stream(RoomEvent.ChatPosted.class)).containsExactly(new RoomEvent.ChatPosted(roomId, sent));
    }

    // Chat is not a Host power: anybody connected may write.
    @Test
    void aMemberWhoIsNotTheHostMayWrite() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, guest, connection);

        assertThat(chat.send(guest, roomId, connection, "hi").senderUserId()).isEqualTo(guest);
    }

    @Test
    void aMessageDoesNotChangeThePlaybackVersion() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).playback("PAUSED", 0, 7, "0 seconds").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        chat.send(host, roomId, connection, "hi");

        assertThat(playbackVersion(roomId)).isEqualTo(7);
    }

    @Test
    void aBadMessageIsRefusedAndNothingIsStoredOrTold() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        assertThatThrownBy(() -> chat.send(host, roomId, connection, "   ")).isInstanceOf(InvalidChatMessageException.class);
        assertThatThrownBy(() -> chat.send(host, roomId, connection, "a".repeat(1001))).isInstanceOf(InvalidChatMessageException.class);

        assertThat(storedMessages(roomId)).isZero();
        assertThat(applicationEvents.stream(RoomEvent.ChatPosted.class)).isEmpty();
    }

    @Test
    void aStrangerIsRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID stranger = fixtures.user("Ana");

        assertThatThrownBy(() -> chat.send(stranger, roomId, UUID.randomUUID(), "hi")).isInstanceOf(MembershipRequiredException.class);
        assertThat(storedMessages(roomId)).isZero();
    }

    @Test
    void aMemberWhoLeftOrWasRemovedIsRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID gone = fixtures.user("Lan");
        fixtures.member(roomId, gone, "LEFT", null);
        UUID removed = fixtures.user("Ana");
        fixtures.member(roomId, removed, "REMOVED", null);

        assertThatThrownBy(() -> chat.send(gone, roomId, UUID.randomUUID(), "hi")).isInstanceOf(MembershipRequiredException.class);
        assertThatThrownBy(() -> chat.send(removed, roomId, UUID.randomUUID(), "hi")).isInstanceOf(MembershipRequiredException.class);
        assertThat(storedMessages(roomId)).isZero();
    }

    // A reserved seat is not a connection: only a member who is connected can talk.
    @Test
    void aMemberWhoIsOnlyReservedIsRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> chat.send(guest, roomId, UUID.randomUUID(), "hi")).isInstanceOf(MembershipRequiredException.class);
    }

    // The member opened the room on another device: the first device's connection can no longer speak for them.
    @Test
    void aReplacedConnectionIsRefused() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID oldConnection = UUID.randomUUID();
        UUID currentConnection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, currentConnection);

        assertThatThrownBy(() -> chat.send(host, roomId, oldConnection, "hi")).isInstanceOf(SessionReplacedException.class);
        assertThat(storedMessages(roomId)).isZero();
    }

    @Test
    void anEndedRoomRefusesAndStoresNothing() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        assertThatThrownBy(() -> chat.send(host, roomId, connection, "hi")).isInstanceOf(RoomEndedException.class);
        assertThat(storedMessages(roomId)).isZero();
    }

    // A room past its deadline that nobody has swept yet is ended by this very request, and the ending is kept (watch-party.md §7.4).
    @Test
    void aRoomPastItsDeadlineIsEndedAndRefuses() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        assertThatThrownBy(() -> chat.send(host, roomId, connection, "hi")).isInstanceOf(RoomEndedException.class);

        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single()).isEqualTo("ENDED");
        assertThat(storedMessages(roomId)).isZero();
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> chat.send(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "hi")).isInstanceOf(RoomNotFoundException.class);
    }

}
