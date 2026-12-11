package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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
import org.springframework.web.socket.CloseStatus;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

import tools.jackson.databind.JsonNode;

// The limits of the room socket (api.md §3.5): how many messages a connection may send, how big a message may be, how long and how many
// connections may wait without authenticating. The limits are set small here so each one is reached quickly.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.websocket.max-messages=5",
        "app.websocket.message-window=1m",
        "app.websocket.max-message-size=2KB",
        "app.websocket.auth-timeout=1s",
        "app.websocket.max-pending=2",
        "app.websocket.watchdog-interval=200ms"})
class RoomSocketLimitsTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private RoomFixtures fixtures;
    private final List<WsTestClient> opened = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fixtures = new RoomFixtures(jdbc);
    }

    @AfterEach
    void closeEverything() throws Exception {
        for (WsTestClient client : opened) {
            client.close();
        }
    }

    private WsTestClient connect(UUID roomId) throws Exception {
        WsTestClient client = WsTestClient.connect(port, roomId);
        opened.add(client);
        return client;
    }

    // A member with a token, who has authenticated on a fresh socket (that is one message of the five).
    private WsTestClient authenticatedMember() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "5 minutes");
        given(jwtDecoder.decode("host-token")).willReturn(Jwt.withTokenValue("host-token").header("alg", "ES256")
                .subject(host.toString()).issuedAt(Instant.now()).expiresAt(Instant.now().plus(Duration.ofMinutes(30))).build());
        WsTestClient client = connect(roomId);
        client.auth("host-token", "auth-1");
        client.awaitType("ROOM_SNAPSHOT");
        return client;
    }

    // Five messages are allowed in the window (AUTH was the first); the next ones are answered with an error and not processed, and the
    // connection stays open.
    @Test
    void tooManyMessagesAreRefusedButTheConnectionStaysOpen() throws Exception {
        WsTestClient client = authenticatedMember();

        for (int i = 0; i < 8; i++) {
            client.send("{\"type\":\"STATE_REQUEST\",\"requestId\":\"s" + i + "\",\"payload\":{}}");
        }

        JsonNode error = client.awaitType("ERROR");
        assertThat(error.path("payload").path("code").stringValue()).isEqualTo("RATE_LIMITED");
        assertThat(client.isClosed()).isFalse();
        // The ones within the limit were answered; the rest only got the error.
        long snapshots = 0;
        while (client.receivesType("ROOM_SNAPSHOT", Duration.ofMillis(300))) {
            snapshots++;
            client.awaitType("ROOM_SNAPSHOT");
        }
        assertThat(snapshots).isLessThan(8);
    }

    @Test
    void aMessageThatIsTooBigClosesTheConnection() throws Exception {
        WsTestClient client = authenticatedMember();

        client.send("{\"type\":\"STATE_REQUEST\",\"payload\":{\"padding\":\"" + "x".repeat(3_000) + "\"}}");

        assertThat(client.awaitClose().getCode()).isEqualTo(CloseStatus.TOO_BIG_TO_PROCESS.getCode());
    }

    @Test
    void aConnectionThatNeverAuthenticatesIsClosedAfterTheDeadline() throws Exception {
        WsTestClient client = connect(UUID.randomUUID());

        JsonNode error = client.next();

        assertThat(error.path("payload").path("code").stringValue()).isEqualTo("AUTH_FAILED");
        assertThat(client.awaitClose().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    // Only two connections may wait for their AUTH at once: the third is turned away at once, so idle sockets cannot pile up.
    @Test
    void connectionsWaitingToAuthenticateAreCapped() throws Exception {
        connect(UUID.randomUUID());
        connect(UUID.randomUUID());

        WsTestClient third = connect(UUID.randomUUID());

        assertThat(third.awaitClose().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
        assertThat(third.awaitClose().getReason()).contains("waiting to authenticate");
    }

}
