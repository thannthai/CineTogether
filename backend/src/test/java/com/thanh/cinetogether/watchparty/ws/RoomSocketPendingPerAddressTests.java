package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.CloseStatus;

import com.thanh.cinetogether.TestcontainersConfiguration;

// One address may keep only a few sockets waiting for their AUTH at once, so a script from one machine cannot use up the room for the real users:
// here 2 of the 50 allowed in all, so the third socket from this address (every test client is 127.0.0.1) is turned away while the limit in all is far off.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.websocket.max-pending=50", "app.websocket.max-pending-per-address=2", "app.websocket.auth-timeout=30s"})
class RoomSocketPendingPerAddressTests {

    @LocalServerPort
    private int port;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final List<WsTestClient> opened = new ArrayList<>();

    @AfterEach
    void closeEverything() throws Exception {
        for (WsTestClient client : opened) {
            client.close();
        }
    }

    private WsTestClient connect() throws Exception {
        WsTestClient client = WsTestClient.connect(port, UUID.randomUUID());
        opened.add(client);
        return client;
    }

    @Test
    void aThirdWaitingSocketFromTheSameAddressIsTurnedAway() throws Exception {
        connect();
        connect();

        WsTestClient third = connect();

        assertThat(third.awaitClose().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
        assertThat(third.awaitClose().getReason()).contains("waiting to authenticate");
    }

}
