package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.time.Duration;
import java.time.Instant;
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

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

import tools.jackson.databind.JsonNode;

// The reason the sweeper exists: a member who only watches does nothing that touches the room, so when the Host's reservation runs out nobody
// would hear that the Host changed. Here the sweeper runs for real (every 200 ms) and the viewer, who sends nothing, is told.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.watch-party.sweeper.enabled=true", "app.watch-party.sweeper.interval=200ms"})
class RoomSweeperSocketTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private WsTestClient viewer;

    @BeforeEach
    void freshRooms() {
        new RoomFixtures(jdbc).clearRooms();
    }

    @AfterEach
    void close() throws Exception {
        if (viewer != null) {
            viewer.close();
        }
    }

    @Test
    void aViewerWhoSendsNothingIsToldWhenTheHostRunsOutOfTime() throws Exception {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        UUID host = fixtures.user("Minh");
        UUID member = fixtures.user("Lan");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        // The Host's seat is reserved for two more seconds; the member's for a long time.
        fixtures.member(roomId, host, "DISCONNECTED", "2 seconds");
        fixtures.member(roomId, member, "DISCONNECTED", "5 minutes");
        Jwt jwt = Jwt.withTokenValue("member-token").header("alg", "ES256").subject(member.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plus(Duration.ofMinutes(30))).build();
        given(jwtDecoder.decode("member-token")).willReturn(jwt);

        viewer = WsTestClient.connect(port, roomId);
        viewer.auth("member-token", "a1");
        viewer.awaitType("ROOM_SNAPSHOT");

        JsonNode first = viewer.awaitType("ROOM_CHANGED");
        JsonNode second = viewer.awaitType("ROOM_CHANGED");

        assertThat(first.path("payload").path("reason").stringValue()).isEqualTo("MEMBER_EXPIRED");
        assertThat(second.path("payload").path("reason").stringValue()).isEqualTo("HOST_CHANGED");
        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class).single()).isEqualTo(member);
    }

}
