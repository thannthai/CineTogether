package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.RoomBusyException;

// A room that is held for long (here: somebody keeps its row locked) must not hold every other caller for as long: a caller who waits for the
// lock gives up after a short time with "the room is busy", so the few database connections are not all stuck behind one room. The limit is 300 ms here.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.watch-party.lock-timeout=300ms")
@AutoConfigureMockMvc
class RoomOperationsLockTimeoutTests {

    @Autowired
    private Rooms rooms;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final ExecutorService holder = Executors.newSingleThreadExecutor();
    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    @AfterEach
    void stop() {
        holder.shutdownNow();
    }

    // Locks the room's row in a transaction of its own and keeps it until released.
    private CountDownLatch holdTheLockOf(UUID roomId) throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> task = holder.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM watch_rooms WHERE id = :id FOR UPDATE").param("id", roomId).query().singleRow();
            locked.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        return release;
    }

    @Test
    void aCallerWhoWaitsTooLongForARoomIsToldItIsBusy() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        CountDownLatch release = holdTheLockOf(roomId);
        try {
            long started = System.nanoTime();

            assertThatThrownBy(() -> rooms.snapshot(host, roomId)).isInstanceOf(RoomBusyException.class);

            Duration waited = Duration.ofNanos(System.nanoTime() - started);
            assertThat(waited).isBetween(Duration.ofMillis(250), Duration.ofSeconds(3));
        } finally {
            release.countDown();
        }
    }

    @Test
    void theRoomWorksAgainOnceTheLockIsReleasedAndAnotherRoomWasNeverHeld() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID otherHost = fixtures.user("Lan");
        UUID otherRoom = fixtures.room("PRIVATE", otherHost).insert();
        fixtures.connectedMember(otherRoom, otherHost, UUID.randomUUID());
        CountDownLatch release = holdTheLockOf(roomId);
        try {
            assertThat(rooms.snapshot(otherHost, otherRoom).room().id()).isEqualTo(otherRoom);
        } finally {
            release.countDown();
        }

        Thread.sleep(200);
        assertThat(rooms.snapshot(host, roomId).room().id()).isEqualTo(roomId);
    }

    @Test
    void overHttpABusyRoomIs503WithTheUsualCode() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        given(jwtDecoder.decode("token-a")).willReturn(Jwt.withTokenValue("token-a").header("alg", "ES256").subject(host.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build());
        CountDownLatch release = holdTheLockOf(roomId);
        try {
            mockMvc.perform(get("/api/v1/rooms/" + roomId).header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        } finally {
            release.countDown();
        }
    }

}
