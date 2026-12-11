package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.CloseStatus;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.application.Rooms;

import tools.jackson.databind.JsonNode;

// The room WebSocket end to end, with a real client on a real port (docs/design/api.md §3): the handshake and AUTH, the snapshot, playback
// commands, what is told to the others, and what happens when members leave, are removed, replaced, or the room ends.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoomSocketTests {

    @LocalServerPort
    private int port;

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    private RoomFixtures fixtures;
    private final List<WsTestClient> opened = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fixtures = new RoomFixtures(jdbc);
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.VALID);
        given(jwtDecoder.decode("bad-token")).willThrow(new BadJwtException("not valid"));
    }

    @AfterEach
    void closeEverything() throws Exception {
        for (WsTestClient client : opened) {
            client.close();
        }
    }

    // ---- helpers ----

    private void tokenFor(String token, UUID userId, Duration life) {
        Jwt jwt = Jwt.withTokenValue(token).header("alg", "ES256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plus(life)).build();
        given(jwtDecoder.decode(token)).willReturn(jwt);
    }

    private WsTestClient connect(UUID roomId) throws Exception {
        WsTestClient client = WsTestClient.connect(port, roomId);
        opened.add(client);
        return client;
    }

    // A room with a Host (token "host-token") and a member (token "member-token"), both holding a reserved seat for five minutes, and a
    // paused playback of a movie at version 3.
    private record Setup(UUID roomId, UUID host, UUID member, UUID memberMembership) {
    }

    private Setup roomWithAHostAndAMember() {
        UUID host = fixtures.user("Minh");
        UUID member = fixtures.user("Lan");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PAUSED", 5_000, 3, "0 seconds").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "5 minutes");
        UUID memberMembership = fixtures.member(roomId, member, "DISCONNECTED", "5 minutes");
        tokenFor("host-token", host, Duration.ofMinutes(30));
        tokenFor("member-token", member, Duration.ofMinutes(30));
        return new Setup(roomId, host, member, memberMembership);
    }

    private WsTestClient connectedAs(Setup room, String token) throws Exception {
        WsTestClient client = connect(room.roomId());
        client.auth(token, "auth-" + token);
        assertThat(client.awaitType("ROOM_SNAPSHOT").path("type").stringValue()).isEqualTo("ROOM_SNAPSHOT");
        return client;
    }

    private String memberStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", roomId)
                .param("user", userId).query(String.class).single();
    }

    private void eventually(Supplier<Boolean> condition, String what) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.get()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Did not happen in time: " + what);
    }

    private static String command(String requestId, String action, long expectedVersion, String extra) {
        return "{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"action\":\"" + action
                + "\",\"expectedVersion\":" + expectedVersion + (extra.isEmpty() ? "" : "," + extra) + "}}";
    }

    private static String code(JsonNode error) {
        return error.path("payload").path("code").stringValue();
    }

    // ---- the handshake and AUTH ----

    @Test
    void aMemberWhoAuthenticatesGetsTheSnapshotAndBecomesConnected() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.auth("member-token", "auth-1");
        JsonNode snapshot = client.next();

        assertThat(snapshot.path("type").stringValue()).isEqualTo("ROOM_SNAPSHOT");
        assertThat(snapshot.path("requestId").stringValue()).isEqualTo("auth-1");
        assertThat(snapshot.path("roomId").stringValue()).isEqualTo(room.roomId().toString());
        assertThat(snapshot.path("occurredAt").isString()).isTrue();
        assertThat(snapshot.path("payload").path("me").path("status").stringValue()).isEqualTo("CONNECTED");
        assertThat(snapshot.path("payload").path("room").path("hostUserId").stringValue()).isEqualTo(room.host().toString());
        assertThat(snapshot.path("payload").path("playback").path("version").longValue()).isEqualTo(3);
        assertThat(memberStatus(room.roomId(), room.member())).isEqualTo("CONNECTED");
    }

    @Test
    void aTokenThatIsNotValidIsRefusedWithoutAnyRoomData() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.auth("bad-token", "auth-1");
        JsonNode error = client.next();

        assertThat(error.path("type").stringValue()).isEqualTo("ERROR");
        assertThat(code(error)).isEqualTo("AUTH_FAILED");
        assertThat(error.path("requestId").stringValue()).isEqualTo("auth-1");
        assertThat(error.toString()).doesNotContain("Minh").doesNotContain("Lan").doesNotContain(room.host().toString());
        assertThat(client.awaitClose().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    @Test
    void aMissingTokenIsRefused() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.send("{\"type\":\"AUTH\",\"requestId\":\"a\",\"payload\":{}}");

        assertThat(code(client.next())).isEqualTo("AUTH_FAILED");
        client.awaitClose();
    }

    // A user who is not a member gets nothing about the room: only an error, and the socket is closed.
    @Test
    void aUserWhoIsNotAMemberIsRefused() throws Exception {
        Setup room = roomWithAHostAndAMember();
        tokenFor("stranger-token", fixtures.user("Stranger"), Duration.ofMinutes(30));
        WsTestClient client = connect(room.roomId());

        client.auth("stranger-token", "auth-1");
        JsonNode error = client.next();

        assertThat(code(error)).isEqualTo("MEMBERSHIP_REQUIRED");
        assertThat(error.toString()).doesNotContain("Minh").doesNotContain("ROOM_SNAPSHOT");
        client.awaitClose();
    }

    @Test
    void aMessageBeforeAuthIsRefusedAndTheSocketClosed() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s1\",\"payload\":{}}");

        JsonNode error = client.next();
        assertThat(code(error)).isEqualTo("AUTH_FAILED");
        assertThat(error.path("requestId").stringValue()).isEqualTo("s1");
        client.awaitClose();
    }

    // Only a message of type AUTH may authenticate: another type that carries a valid token in its payload must not.
    @Test
    void aMessageOfAnotherTypeCarryingAValidTokenDoesNotAuthenticate() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s1\",\"payload\":{\"accessToken\":\"member-token\"}}");

        assertThat(code(client.next())).isEqualTo("AUTH_FAILED");
        client.awaitClose();
        assertThat(memberStatus(room.roomId(), room.member())).isEqualTo("DISCONNECTED");
    }

    @Test
    void aMessageThatIsNotJsonBeforeAuthClosesTheSocket() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connect(room.roomId());

        client.send("this is not json");

        assertThat(code(client.next())).isEqualTo("VALIDATION_ERROR");
        client.awaitClose();
    }

    @Test
    void anEndedRoomRefusesTheAuthentication() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(roomId, host, "DISCONNECTED", "5 minutes");
        tokenFor("host-token", host, Duration.ofMinutes(30));
        WsTestClient client = connect(roomId);

        client.auth("host-token", "auth-1");

        assertThat(code(client.next())).isEqualTo("ROOM_ENDED");
        client.awaitClose();
    }

    @Test
    void anUnknownRoomIsRefused() throws Exception {
        tokenFor("any-token", fixtures.user("Anyone"), Duration.ofMinutes(30));
        WsTestClient client = connect(UUID.randomUUID());

        client.auth("any-token", "auth-1");

        assertThat(code(client.next())).isEqualTo("ROOM_NOT_FOUND");
        client.awaitClose();
    }

    @Test
    void aRoomIdThatIsNotAUuidClosesTheSocketAtOnce() throws Exception {
        WsTestClient client = WsTestClient.connect(port, "not-a-uuid", null);
        opened.add(client);

        assertThat(client.awaitClose().getCode()).isEqualTo(CloseStatus.BAD_DATA.getCode());
    }

    // ---- the origin ----

    @Test
    void aPageOfAnotherSiteCannotOpenTheSocket() {
        assertThatThrownBy(() -> WsTestClient.connect(port, UUID.randomUUID().toString(), "http://evil.example"))
                .hasMessageContaining("403");
    }

    @Test
    void theFrontendOfTheApplicationCanOpenTheSocket() throws Exception {
        WsTestClient client = WsTestClient.connect(port, UUID.randomUUID().toString(), "http://localhost:5173");
        opened.add(client);

        assertThat(client.isClosed()).isFalse();
    }

    // ---- the snapshot ----

    @Test
    void aConnectedMemberCanAskForTheSnapshotAgain() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connectedAs(room, "member-token");

        client.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s1\",\"payload\":{}}");
        JsonNode snapshot = client.awaitType("ROOM_SNAPSHOT");

        assertThat(snapshot.path("requestId").stringValue()).isEqualTo("s1");
        assertThat(snapshot.path("payload").path("me").path("status").stringValue()).isEqualTo("CONNECTED");
    }

    @Test
    void anUnknownMessageTypeIsAnsweredWithAnErrorAndTheSocketStaysOpen() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient client = connectedAs(room, "member-token");

        client.send("{\"type\":\"DANCE\",\"requestId\":\"d1\",\"payload\":{}}");
        JsonNode error = client.awaitType("ERROR");

        assertThat(code(error)).isEqualTo("UNKNOWN_MESSAGE_TYPE");
        assertThat(error.path("requestId").stringValue()).isEqualTo("d1");
        client.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s2\",\"payload\":{}}");
        assertThat(client.awaitType("ROOM_SNAPSHOT").path("requestId").stringValue()).isEqualTo("s2");
    }

    // ---- the chat ----

    private static String chat(String requestId, String content) {
        return "{\"type\":\"CHAT_SEND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"content\":\"" + content + "\"}}";
    }

    @Test
    void aMessageIsToldToEveryoneInTheRoomAndAcknowledgedToTheSender() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        member.send(chat("c1", "Xin chào!"));

        JsonNode ack = member.awaitType("COMMAND_ACK");
        JsonNode toSender = member.awaitType("CHAT_MESSAGE");
        JsonNode toHost = host.awaitType("CHAT_MESSAGE");
        assertThat(ack.path("requestId").stringValue()).isEqualTo("c1");
        assertThat(ack.path("payload").path("messageId").longValue()).isEqualTo(toSender.path("payload").path("id").longValue());
        assertThat(toHost.path("roomId").stringValue()).isEqualTo(room.roomId().toString());
        assertThat(toHost.path("payload").path("senderUserId").stringValue()).isEqualTo(room.member().toString());
        assertThat(toHost.path("payload").path("senderDisplayName").stringValue()).isEqualTo("Lan");
        assertThat(toHost.path("payload").path("content").stringValue()).isEqualTo("Xin chào!");
        assertThat(toHost.path("payload").path("createdAt").stringValue()).isNotBlank();
        assertThat(jdbc.sql("SELECT count(*) FROM room_chat_messages WHERE room_id = :id").param("id", room.roomId()).query(Integer.class).single())
                .isEqualTo(1);
    }

    @Test
    void aBadMessageGetsAnErrorAndTheSocketStaysOpen() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        member.send(chat("c1", "   "));
        JsonNode error = member.awaitType("ERROR");
        member.send("{\"type\":\"CHAT_SEND\",\"requestId\":\"c2\",\"payload\":{}}");
        JsonNode missing = member.awaitType("ERROR");
        member.send("{\"type\":\"CHAT_SEND\",\"requestId\":\"c3\",\"payload\":{\"content\":42}}");
        JsonNode notText = member.awaitType("ERROR");

        assertThat(code(error)).isEqualTo("VALIDATION_ERROR");
        assertThat(error.path("requestId").stringValue()).isEqualTo("c1");
        assertThat(code(missing)).isEqualTo("VALIDATION_ERROR");
        assertThat(code(notText)).isEqualTo("VALIDATION_ERROR");
        assertThat(host.receivesType("CHAT_MESSAGE", Duration.ofMillis(300))).isFalse();
        member.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s1\",\"payload\":{}}");
        assertThat(member.awaitType("ROOM_SNAPSHOT").path("requestId").stringValue()).isEqualTo("s1");
    }

    @Test
    void aMessageDoesNotReachAnotherRoom() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient member = connectedAs(room, "member-token");
        UUID otherHost = fixtures.user("Ana");
        UUID otherRoom = fixtures.room("PRIVATE", otherHost).insert();
        fixtures.member(otherRoom, otherHost, "DISCONNECTED", "5 minutes");
        tokenFor("other-token", otherHost, Duration.ofMinutes(30));
        WsTestClient outsider = connect(otherRoom);
        outsider.auth("other-token", "a1");
        outsider.awaitType("ROOM_SNAPSHOT");

        member.send(chat("c1", "private talk"));

        member.awaitType("CHAT_MESSAGE");
        assertThat(outsider.receivesType("CHAT_MESSAGE", Duration.ofMillis(300))).isFalse();
    }

    @Test
    void aRoomThatEndedRefusesAMessageAndClosesTheSocket() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient member = connectedAs(room, "member-token");
        jdbc.sql("UPDATE watch_rooms SET status = 'ENDED', ended_at = now(), end_reason = 'HOST_ENDED' WHERE id = :id").param("id", room.roomId()).update();

        member.send(chat("c1", "hi"));

        assertThat(code(member.awaitType("ERROR"))).isEqualTo("ROOM_ENDED");
        member.awaitClose();
    }

    // ---- nobody at the remote ----

    @Test
    void whenTheHostsSocketClosesThePlaybackPausesAndTheOthersAreTold() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");
        host.send(command("c1", "PLAY", 3, ""));
        host.awaitType("COMMAND_ACK");
        member.awaitType("PLAYBACK_UPDATED");

        host.close();

        JsonNode paused = member.awaitType("PLAYBACK_UPDATED");
        assertThat(paused.path("payload").path("status").stringValue()).isEqualTo("PAUSED");
        assertThat(paused.path("payload").path("version").longValue()).isEqualTo(5L);
    }

    // ---- the playback ----

    @Test
    void theHostPlaysAndEveryoneHearsTheNewState() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        host.send(command("c1", "PLAY", 3, ""));
        JsonNode ack = host.awaitType("COMMAND_ACK");
        JsonNode hostUpdate = host.awaitType("PLAYBACK_UPDATED");
        JsonNode memberUpdate = member.awaitType("PLAYBACK_UPDATED");

        assertThat(ack.path("requestId").stringValue()).isEqualTo("c1");
        assertThat(ack.path("payload").path("version").longValue()).isEqualTo(4);
        for (JsonNode update : List.of(hostUpdate, memberUpdate)) {
            assertThat(update.path("payload").path("status").stringValue()).isEqualTo("PLAYING");
            assertThat(update.path("payload").path("version").longValue()).isEqualTo(4);
            assertThat(update.path("payload").path("positionMs").longValue()).isEqualTo(5_000);
            assertThat(update.path("payload").path("selection").path("movieId").stringValue()).isEqualTo("movie-1");
            assertThat(update.path("occurredAt").isString()).isTrue();
        }
    }

    @Test
    void aMemberWhoIsNotTheHostCannotChangeThePlayback() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        member.send(command("c1", "PLAY", 3, ""));

        JsonNode error = member.awaitType("ERROR");
        assertThat(code(error)).isEqualTo("HOST_ONLY");
        assertThat(error.path("requestId").stringValue()).isEqualTo("c1");
        assertThat(host.receivesType("PLAYBACK_UPDATED", Duration.ofMillis(500))).isFalse();
    }

    @Test
    void aStaleCommandIsRefusedWithTheCurrentVersion() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");

        host.send(command("c1", "PLAY", 1, ""));

        JsonNode error = host.awaitType("ERROR");
        assertThat(code(error)).isEqualTo("STALE_PLAYBACK_VERSION");
        assertThat(error.path("payload").path("currentVersion").longValue()).isEqualTo(3);
    }

    @Test
    void seekAndSelectWork() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");

        host.send(command("c1", "SEEK", 3, "\"positionMs\":90000"));
        assertThat(host.awaitType("PLAYBACK_UPDATED").path("payload").path("positionMs").longValue()).isEqualTo(90_000);
        host.send(command("c2", "SELECT", 4, "\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"movie-2\"}"));
        JsonNode selected = host.awaitType("PLAYBACK_UPDATED");

        assertThat(selected.path("payload").path("selection").path("movieId").stringValue()).isEqualTo("movie-2");
        assertThat(selected.path("payload").path("status").stringValue()).isEqualTo("PAUSED");
        assertThat(selected.path("payload").path("positionMs").longValue()).isZero();
        assertThat(selected.path("payload").path("version").longValue()).isEqualTo(5);
    }

    @Test
    void commandsThatAreNotWellFormedAreRefusedAndNothingChanges() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");

        host.send("{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"c1\",\"payload\":{\"expectedVersion\":3}}");
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("VALIDATION_ERROR");
        host.send("{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"c2\",\"payload\":{\"action\":\"PLAY\"}}");
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("VALIDATION_ERROR");
        host.send(command("c3", "SEEK", 3, "\"positionMs\":-5"));
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("VALIDATION_ERROR");
        host.send(command("c4", "SELECT", 3, "\"selection\":{\"providerKey\":\"kkphim\"}"));
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("VALIDATION_ERROR");

        assertThat(jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", room.roomId()).query(Long.class).single())
                .isEqualTo(3L);
    }

    @Test
    void aMovieThatDoesNotExistCannotBeSelected() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.MOVIE_NOT_FOUND);

        host.send(command("c1", "SELECT", 3, "\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"nope\"}"));

        assertThat(code(host.awaitType("ERROR"))).isEqualTo("INVALID_SELECTION");
    }

    @Test
    void aProviderThatCannotBeAskedIsToldApart() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        given(selectionCheck.check(any(), any(), any())).willThrow(new IllegalStateException("provider down"));

        host.send(command("c1", "SELECT", 3, "\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"movie-2\"}"));

        assertThat(code(host.awaitType("ERROR"))).isEqualTo("PROVIDER_UNAVAILABLE");
    }

    // ---- who is told what ----

    @Test
    void whenSomeoneConnectsTheOthersAreToldButNotThem() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");

        WsTestClient member = connectedAs(room, "member-token");

        JsonNode changed = host.awaitType("ROOM_CHANGED");
        assertThat(changed.path("payload").path("reason").stringValue()).isEqualTo("MEMBER_RECONNECTED");
        assertThat(member.receivesType("ROOM_CHANGED", Duration.ofMillis(500))).isFalse();
    }

    @Test
    void aMemberWhoLosesTheConnectionKeepsTheSlotAndTheOthersAreTold() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");
        host.awaitType("ROOM_CHANGED");

        member.close();

        JsonNode changed = host.awaitType("ROOM_CHANGED");
        assertThat(changed.path("payload").path("reason").stringValue()).isEqualTo("MEMBER_DISCONNECTED");
        eventually(() -> "DISCONNECTED".equals(memberStatus(room.roomId(), room.member())), "the member is disconnected");
    }

    @Test
    void theHostLosingTheConnectionIsStillTheHost() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        connectedAs(room, "member-token");

        host.close();

        eventually(() -> "DISCONNECTED".equals(memberStatus(room.roomId(), room.host())), "the Host is disconnected");
        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", room.roomId()).query(UUID.class).single())
                .isEqualTo(room.host());
    }

    // ---- the same member from another device ----

    @Test
    void aSecondConnectionOfTheSameMemberReplacesTheFirstAndTheOldCloseChangesNothing() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient first = connectedAs(room, "member-token");

        WsTestClient second = connectedAs(room, "member-token");

        assertThat(first.awaitType("SESSION_REPLACED").path("type").stringValue()).isEqualTo("SESSION_REPLACED");
        first.awaitClose();
        // The old socket has closed, and the server has heard about it; the member is still connected through the new one.
        Thread.sleep(500);
        assertThat(memberStatus(room.roomId(), room.member())).isEqualTo("CONNECTED");
        second.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s1\",\"payload\":{}}");
        assertThat(second.awaitType("ROOM_SNAPSHOT").path("payload").path("me").path("status").stringValue()).isEqualTo("CONNECTED");
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", room.roomId())
                .param("user", room.member()).query(Integer.class).single()).isEqualTo(1);
    }

    // ---- what the operations of the room do to the connections ----

    @Test
    void aMemberRemovedByTheHostIsToldAndDisconnected() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");
        host.awaitType("ROOM_CHANGED");

        rooms.kick(room.host(), room.roomId(), room.memberMembership());

        assertThat(member.awaitType("MEMBER_KICKED").path("type").stringValue()).isEqualTo("MEMBER_KICKED");
        member.awaitClose();
        assertThat(host.awaitType("ROOM_CHANGED").path("payload").path("reason").stringValue()).isEqualTo("MEMBER_REMOVED");
        assertThat(memberStatus(room.roomId(), room.member())).isEqualTo("REMOVED");
    }

    @Test
    void aMemberWhoLeavesHasTheSocketClosedAndTheOthersAreTold() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");
        host.awaitType("ROOM_CHANGED");

        rooms.leave(room.member(), room.roomId());

        member.awaitClose();
        assertThat(host.awaitType("ROOM_CHANGED").path("payload").path("reason").stringValue()).isEqualTo("MEMBER_LEFT");
    }

    @Test
    void whenTheHostEndsTheRoomEveryoneIsToldAndDisconnected() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        rooms.end(room.host(), room.roomId());

        assertThat(host.awaitType("ROOM_ENDED").path("payload").path("reason").stringValue()).isEqualTo("HOST_ENDED");
        assertThat(member.awaitType("ROOM_ENDED").path("payload").path("reason").stringValue()).isEqualTo("HOST_ENDED");
        host.awaitClose();
        member.awaitClose();
    }

    @Test
    void afterTheHostHandsTheRoomOverOnlyTheNewHostCanChangeThePlayback() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        WsTestClient member = connectedAs(room, "member-token");

        rooms.transferHost(room.host(), room.roomId(), room.memberMembership());

        assertThat(host.awaitType("ROOM_CHANGED").path("payload").path("reason").stringValue()).isIn("MEMBER_RECONNECTED", "HOST_CHANGED");
        host.send(command("c1", "PLAY", 3, ""));
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("HOST_ONLY");
        member.send(command("c2", "PLAY", 3, ""));
        assertThat(member.awaitType("COMMAND_ACK").path("payload").path("version").longValue()).isEqualTo(4);
    }

    // ---- the token ----

    @Test
    void aNewTokenOfTheSameUserRenewsTheConnection() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient member = connectedAs(room, "member-token");
        tokenFor("member-token-2", room.member(), Duration.ofMinutes(30));

        member.auth("member-token-2", "renew-1");

        JsonNode ack = member.awaitType("COMMAND_ACK");
        assertThat(ack.path("requestId").stringValue()).isEqualTo("renew-1");
        assertThat(member.isClosed()).isFalse();
    }

    // A token cannot be used to take over the connection of somebody else.
    @Test
    void aTokenOfAnotherUserCannotRenewTheConnection() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient member = connectedAs(room, "member-token");

        member.auth("host-token", "renew-1");

        assertThat(code(member.awaitType("ERROR"))).isEqualTo("AUTH_FAILED");
        member.awaitClose();
    }

    // The token ran out and was not renewed: the socket is closed (api.md §3.5), and the member keeps the slot for the grace period.
    @Test
    void aTokenThatRanOutWithoutRenewalClosesTheSocket() throws Exception {
        Setup room = roomWithAHostAndAMember();
        tokenFor("short-token", room.member(), Duration.ofSeconds(2));
        WsTestClient member = connectedAs(room, "short-token");

        assertThat(code(member.awaitType("ERROR"))).isEqualTo("TOKEN_EXPIRED");
        member.awaitClose();
        eventually(() -> "DISCONNECTED".equals(memberStatus(room.roomId(), room.member())), "the member is disconnected");
    }

    @Test
    void aCommandWithAnExpiredTokenIsRefused() throws Exception {
        Setup room = roomWithAHostAndAMember();
        tokenFor("short-token", room.host(), Duration.ofSeconds(1));
        WsTestClient host = connectedAs(room, "short-token");
        Thread.sleep(1_200);

        // The watchdog may already have told the client and closed the socket, so a send that finds it closed is no failure.
        try {
            host.send(command("c1", "PLAY", 3, ""));
        } catch (IllegalStateException alreadyClosed) {
            // fine: the ERROR below is the watchdog's
        }

        // Either the command itself or the watchdog notices first; either way the answer is the same and nothing changed.
        assertThat(code(host.awaitType("ERROR"))).isEqualTo("TOKEN_EXPIRED");
        assertThat(jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", room.roomId()).query(Long.class).single())
                .isEqualTo(3L);
    }

    @Test
    void theHostRoleIsGivenToTheFirstMemberWhoConnectsToARoomAwaitingAHost() throws Exception {
        UUID roomId = fixtures.room("PUBLIC", null).insert();
        UUID guest = fixtures.user("Lan");
        fixtures.member(roomId, guest, "DISCONNECTED", "5 minutes");
        tokenFor("guest-token", guest, Duration.ofMinutes(30));
        WsTestClient client = connect(roomId);

        client.auth("guest-token", "auth-1");
        JsonNode snapshot = client.awaitType("ROOM_SNAPSHOT");

        assertThat(snapshot.path("payload").path("room").path("hostUserId").stringValue()).isEqualTo(guest.toString());
    }

    // A message from the server that answers no request carries no "requestId" at all, rather than a null one.
    @Test
    void aMessageThatAnswersNoRequestHasNoRequestId() throws Exception {
        Setup room = roomWithAHostAndAMember();
        WsTestClient host = connectedAs(room, "host-token");
        connectedAs(room, "member-token");

        JsonNode changed = host.awaitType("ROOM_CHANGED");

        assertThat(changed.has("requestId")).isFalse();
    }

}
