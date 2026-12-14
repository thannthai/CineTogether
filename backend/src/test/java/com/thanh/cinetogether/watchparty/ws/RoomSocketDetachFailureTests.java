package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.application.Rooms;

// End to end: the socket of a connected member closes at the moment the database fails, and the release is not lost: the member is released by
// the retry, not left CONNECTED (the Host then could not be replaced and the room would run for hours with nobody at the remote).
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoomSocketDetachFailureTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DetachRetries retries;

    @MockitoSpyBean
    private Rooms rooms;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private String status(UUID roomId, UUID userId) {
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

    @Test
    void aMemberWhoseReleaseFailedWhenTheSocketClosedIsReleasedByTheRetry() throws Exception {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PAUSED", 5_000, 3, "0 seconds").insert();
        fixtures.member(roomId, host, "DISCONNECTED", "5 minutes");
        given(jwtDecoder.decode("host-token")).willReturn(Jwt.withTokenValue("host-token").header("alg", "ES256").subject(host.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(1800)).build());
        // The first release (made when the socket closes) fails like a database that hiccups; later ones work.
        doThrow(new IllegalStateException("db hiccup")).doCallRealMethod().when(rooms).detach(any(), any(), any());

        WsTestClient client = WsTestClient.connect(port, roomId);
        client.auth("host-token", "auth-1");
        client.awaitType("ROOM_SNAPSHOT");
        assertThat(status(roomId, host)).isEqualTo("CONNECTED");
        client.close();

        eventually(() -> retries.pending() == 1, "the failed release is remembered");
        assertThat(status(roomId, host)).isEqualTo("CONNECTED");

        retries.retry(Instant.now());

        assertThat(status(roomId, host)).isEqualTo("DISCONNECTED");
        assertThat(retries.pending()).isZero();
    }

}
