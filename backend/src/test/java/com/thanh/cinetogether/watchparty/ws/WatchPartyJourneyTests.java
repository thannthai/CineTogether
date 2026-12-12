package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.watchparty.RoomFixtures;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// Whole journeys of a room, the way real people use it: REST calls and WebSockets of several users at once, on a real port and a real
// database. The tests of the single rules are elsewhere; these show that the pieces fit together (docs/development/watch-party-plan.md 6.1).
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WatchPartyJourneyTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<WsTestClient> opened = new ArrayList<>();
    private RoomFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new RoomFixtures(jdbc);
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.VALID);
    }

    @AfterEach
    void closeEverything() throws Exception {
        for (WsTestClient client : opened) {
            client.close();
        }
    }

    // ---- helpers ----

    // A person: a profile row and a token that the fake decoder accepts. The token is the name, which keeps the tests readable.
    private record Person(String name, UUID id, String token) {
    }

    private Person person(String name) {
        UUID id = fixtures.user(name);
        String token = name + "-token-" + id;
        Jwt jwt = Jwt.withTokenValue(token).header("alg", "ES256").subject(id.toString()).issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofMinutes(30))).build();
        given(jwtDecoder.decode(token)).willReturn(jwt);
        return new Person(name, id, token);
    }

    private record Response(int status, JsonNode body) {

        String text(String field) {
            return body.path(field).stringValue();
        }

    }

    // The token may be null for a call without one.
    private Response rest(String method, String path, Person who, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (who != null) {
            request.header("Authorization", "Bearer " + who.token());
        }
        if (body != null) {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode parsed = response.body().isBlank() ? JSON.createObjectNode() : JSON.readTree(response.body());
        return new Response(response.statusCode(), parsed);
    }

    private WsTestClient connect(UUID roomId, Person who) throws Exception {
        WsTestClient client = WsTestClient.connect(port, roomId);
        opened.add(client);
        client.auth(who.token(), "auth-" + who.name());
        assertThat(client.awaitType("ROOM_SNAPSHOT").path("payload").path("me").path("status").stringValue()).isEqualTo("CONNECTED");
        return client;
    }

    private static String command(String requestId, String action, long expectedVersion, String extra) {
        return "{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"action\":\"" + action
                + "\",\"expectedVersion\":" + expectedVersion + (extra.isEmpty() ? "" : "," + extra) + "}}";
    }

    private static String chat(String requestId, String content) {
        return "{\"type\":\"CHAT_SEND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"content\":\"" + content + "\"}}";
    }

    // Earlier ROOM_CHANGED messages (somebody joined, somebody was removed) may still be waiting: skip them until the reason wanted.
    private static void awaitRoomChanged(WsTestClient client, String reason) throws Exception {
        for (int i = 0; i < 10; i++) {
            if (reason.equals(client.awaitType("ROOM_CHANGED").path("payload").path("reason").stringValue())) {
                return;
            }
        }
        throw new AssertionError("No ROOM_CHANGED with the reason " + reason);
    }

    private static String code(JsonNode error) {
        return error.path("payload").path("code").stringValue();
    }

    private String roomColumn(UUID roomId, String column) {
        return jdbc.sql("SELECT CAST(" + column + " AS text) FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single();
    }

    private long storedVersion(UUID roomId) {
        return jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", roomId).query(Long.class).single();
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

    // A public room that Minh created, with a movie chosen; returns its id and invitation code.
    private record Created(UUID roomId, String inviteCode) {
    }

    private Created createPublicRoom(Person host) throws Exception {
        Response created = rest("POST", "/api/v1/rooms", host,
                "{\"visibility\":\"PUBLIC\",\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"movie-1\",\"episodeId\":\"ep-1\"}}");
        assertThat(created.status()).isEqualTo(201);
        return new Created(UUID.fromString(created.text("roomId")), created.text("inviteCode"));
    }

    // ---- the whole life of a room ----

    @Test
    void aRoomFromItsCreationToItsEnd() throws Exception {
        Person minh = person("Minh");
        Person lan = person("Lan");
        Person huy = person("Huy");

        // Minh creates a PUBLIC room and connects; the creator is the Host.
        Created room = createPublicRoom(minh);
        WsTestClient host = connect(room.roomId(), minh);
        assertThat(roomColumn(room.roomId(), "host_user_id")).isEqualTo(minh.id().toString());

        // Lan finds it by its id, Huy has the invitation code; a join only reserves a seat, a connection makes it real.
        Response lanJoined = rest("POST", "/api/v1/rooms/join", lan, "{\"roomId\":\"" + room.roomId() + "\"}");
        Response huyJoined = rest("POST", "/api/v1/rooms/join", huy, "{\"inviteCode\":\"" + room.inviteCode() + "\"}");
        assertThat(lanJoined.status()).isEqualTo(200);
        assertThat(huyJoined.status()).isEqualTo(200);
        assertThat(lanJoined.text("status")).isEqualTo("DISCONNECTED");
        assertThat(roomColumn(room.roomId(), "host_user_id")).isEqualTo(minh.id().toString());
        WsTestClient lanSocket = connect(room.roomId(), lan);
        WsTestClient huySocket = connect(room.roomId(), huy);
        host.awaitType("ROOM_CHANGED");

        // The public preview, with no token, says nothing that would identify a member or let a stranger in.
        Response preview = rest("GET", "/api/v1/public-rooms/" + room.roomId(), null, null);
        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.body().toString()).doesNotContain(room.inviteCode()).doesNotContain(lan.id().toString())
                .doesNotContain(huy.id().toString()).doesNotContain(minh.id().toString());

        // The Host plays and seeks; everyone hears each change with the next version.
        host.send(command("c1", "PLAY", 0, ""));
        assertThat(host.awaitType("COMMAND_ACK").path("payload").path("version").longValue()).isEqualTo(1);
        for (WsTestClient viewer : List.of(lanSocket, huySocket)) {
            JsonNode update = viewer.awaitType("PLAYBACK_UPDATED");
            assertThat(update.path("payload").path("status").stringValue()).isEqualTo("PLAYING");
            assertThat(update.path("payload").path("version").longValue()).isEqualTo(1);
        }
        host.send(command("c2", "SEEK", 1, "\"positionMs\":90000"));
        host.awaitType("COMMAND_ACK");
        for (WsTestClient viewer : List.of(lanSocket, huySocket)) {
            assertThat(viewer.awaitType("PLAYBACK_UPDATED").path("payload").path("positionMs").longValue()).isEqualTo(90_000);
        }

        // A viewer cannot touch the playback, and nothing changes.
        lanSocket.send(command("c3", "PAUSE", 2, ""));
        assertThat(code(lanSocket.awaitType("ERROR"))).isEqualTo("HOST_ONLY");
        assertThat(storedVersion(room.roomId())).isEqualTo(2);

        // Chat: the sender is acknowledged, the whole room reads it, and the history keeps it for a member who asks.
        lanSocket.send(chat("m1", "Xin chào!"));
        lanSocket.awaitType("COMMAND_ACK");
        for (WsTestClient everyone : List.of(host, lanSocket, huySocket)) {
            assertThat(everyone.awaitType("CHAT_MESSAGE").path("payload").path("content").stringValue()).isEqualTo("Xin chào!");
        }
        Response history = rest("GET", "/api/v1/rooms/" + room.roomId() + "/messages", huy, null);
        assertThat(history.status()).isEqualTo(200);
        assertThat(history.body().toString()).contains("Xin chào!");

        // The Host removes Huy: he is told, his socket closes, and the room refuses everything he tries afterwards.
        Response kicked = rest("POST", "/api/v1/rooms/" + room.roomId() + "/members/" + huyJoined.text("membershipId") + "/kick", minh, null);
        assertThat(kicked.status()).isEqualTo(204);
        huySocket.awaitType("MEMBER_KICKED");
        huySocket.awaitClose();
        assertThat(rest("GET", "/api/v1/rooms/" + room.roomId(), huy, null).status()).isEqualTo(403);
        assertThat(rest("GET", "/api/v1/rooms/" + room.roomId() + "/messages", huy, null).status()).isEqualTo(403);
        assertThat(memberStatus(room.roomId(), huy.id())).isEqualTo("REMOVED");

        // The Host leaves and Lan, who is connected, takes over; from then on only she may drive the playback.
        Response left = rest("POST", "/api/v1/rooms/" + room.roomId() + "/leave", minh, null);
        assertThat(left.status()).isEqualTo(200);
        assertThat(left.text("outcome")).isEqualTo("HOST_TRANSFERRED");
        assertThat(left.text("newHostUserId")).isEqualTo(lan.id().toString());
        host.awaitClose();
        awaitRoomChanged(lanSocket, "HOST_CHANGED");
        lanSocket.send(command("c4", "PAUSE", 2, ""));
        assertThat(lanSocket.awaitType("COMMAND_ACK").path("payload").path("version").longValue()).isEqualTo(3);

        // The new Host ends the room: she is told why, the socket closes, and the room is gone for everybody.
        assertThat(rest("POST", "/api/v1/rooms/" + room.roomId() + "/end", lan, null).status()).isEqualTo(204);
        assertThat(lanSocket.awaitType("ROOM_ENDED").path("payload").path("reason").stringValue()).isEqualTo("HOST_ENDED");
        lanSocket.awaitClose();
        assertThat(roomColumn(room.roomId(), "status")).isEqualTo("ENDED");
        assertThat(roomColumn(room.roomId(), "end_reason")).isEqualTo("HOST_ENDED");
        assertThat(rest("GET", "/api/v1/rooms/" + room.roomId(), lan, null).status()).isEqualTo(410);
        assertThat(rest("GET", "/api/v1/public-rooms/" + room.roomId(), null, null).status()).isEqualTo(410);
        assertThat(rest("POST", "/api/v1/rooms/join", huy, "{\"inviteCode\":\"" + room.inviteCode() + "\"}").status()).isEqualTo(410);
    }

    // ---- the Host's connection is lost ----

    @Test
    void whenTheHostDropsThePlaybackPausesAndAHostWhoComesBackGetsTheRemoteAgain() throws Exception {
        Person minh = person("Minh");
        Person lan = person("Lan");
        Created room = createPublicRoom(minh);
        WsTestClient host = connect(room.roomId(), minh);
        rest("POST", "/api/v1/rooms/join", lan, "{\"inviteCode\":\"" + room.inviteCode() + "\"}");
        WsTestClient viewer = connect(room.roomId(), lan);
        host.send(command("c1", "PLAY", 0, ""));
        host.awaitType("COMMAND_ACK");
        viewer.awaitType("PLAYBACK_UPDATED");

        host.close();

        // Nobody holds the remote, so the room stops where it had got to instead of running ahead of a Host who is not there.
        JsonNode paused = viewer.awaitType("PLAYBACK_UPDATED");
        assertThat(paused.path("payload").path("status").stringValue()).isEqualTo("PAUSED");
        assertThat(paused.path("payload").path("version").longValue()).isEqualTo(2);
        assertThat(roomColumn(room.roomId(), "host_user_id")).isEqualTo(minh.id().toString());

        // Within the 30 seconds the Host connects again: the same seat, still the Host, and the next command is accepted.
        WsTestClient back = connect(room.roomId(), minh);
        back.send(command("c2", "PLAY", 2, ""));
        assertThat(back.awaitType("COMMAND_ACK").path("payload").path("version").longValue()).isEqualTo(3);
        assertThat(viewer.awaitType("PLAYBACK_UPDATED").path("payload").path("status").stringValue()).isEqualTo("PLAYING");
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", room.roomId())
                .param("user", minh.id()).query(Integer.class).single()).isEqualTo(1);
    }

    // ---- a member's connection is lost ----

    @Test
    void aMemberWhoReconnectsWithinTheReservationKeepsTheSameSeat() throws Exception {
        Person minh = person("Minh");
        Person lan = person("Lan");
        Created room = createPublicRoom(minh);
        WsTestClient host = connect(room.roomId(), minh);
        Response joined = rest("POST", "/api/v1/rooms/join", lan, "{\"inviteCode\":\"" + room.inviteCode() + "\"}");
        WsTestClient first = connect(room.roomId(), lan);
        host.awaitType("ROOM_CHANGED");

        first.close();

        eventually(() -> "DISCONNECTED".equals(memberStatus(room.roomId(), lan.id())), "the closed socket releases the member");
        assertThat(jdbc.sql("SELECT reconnect_deadline_at IS NOT NULL FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", room.roomId()).param("user", lan.id()).query(Boolean.class).single()).isTrue();
        WsTestClient second = connect(room.roomId(), lan);
        second.send(chat("m1", "Mình về rồi"));
        second.awaitType("COMMAND_ACK");
        assertThat(host.awaitType("CHAT_MESSAGE").path("payload").path("content").stringValue()).isEqualTo("Mình về rồi");
        assertThat(memberStatus(room.roomId(), lan.id())).isEqualTo("CONNECTED");
        assertThat(jdbc.sql("SELECT id FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", room.roomId())
                .param("user", lan.id()).query(UUID.class).list()).containsExactly(UUID.fromString(joined.text("membershipId")));
    }

    // ---- the same person on two devices ----

    @Test
    void aMemberWhoOpensTheRoomOnAnotherDeviceMovesThereAndTheOldDeviceCannotSpeak() throws Exception {
        Person minh = person("Minh");
        Person lan = person("Lan");
        Created room = createPublicRoom(minh);
        WsTestClient host = connect(room.roomId(), minh);
        rest("POST", "/api/v1/rooms/join", lan, "{\"inviteCode\":\"" + room.inviteCode() + "\"}");
        WsTestClient phone = connect(room.roomId(), lan);
        host.awaitType("ROOM_CHANGED");

        WsTestClient laptop = connect(room.roomId(), lan);

        phone.awaitType("SESSION_REPLACED");
        phone.awaitClose();
        laptop.send(chat("m1", "Từ laptop"));
        laptop.awaitType("COMMAND_ACK");
        assertThat(host.awaitType("CHAT_MESSAGE").path("payload").path("content").stringValue()).isEqualTo("Từ laptop");
        // The late close of the old socket must not have taken the seat away from the new one.
        Thread.sleep(300);
        assertThat(memberStatus(room.roomId(), lan.id())).isEqualTo("CONNECTED");
    }

}
