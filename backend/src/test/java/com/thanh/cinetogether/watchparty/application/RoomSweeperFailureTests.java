package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// One room that cannot be processed must not keep the sweeper from the others.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomSweeperFailureTests {

    @Autowired
    private RoomSweeper sweeper;

    @MockitoSpyBean
    private RoomOperations operations;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aRoomThatFailsDoesNotStopTheOthers() {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
        UUID host = fixtures.user("Minh");
        UUID broken = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        UUID fine = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
        doThrow(new IllegalStateException("boom")).when(operations).run(eq(broken), any());

        sweeper.sweep(Instant.now());

        assertThat(status(fine)).isEqualTo("ENDED");
        assertThat(status(broken)).isEqualTo("ACTIVE");
    }

    private String status(UUID roomId) {
        return jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single();
    }

}
