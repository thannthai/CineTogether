package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.MediaUnavailableException;

// Without the three media settings there is no media server: the answer is "unavailable", even for a member of the room.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@TestPropertySource(properties = {"app.media.livekit.url=", "app.media.livekit.api-key=", "app.media.livekit.api-secret="})
class RoomMediaUnavailableTests {

    @Autowired
    private RoomMedia roomMedia;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void thereIsNoTokenEvenForAMember() {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThatThrownBy(() -> roomMedia.join(host, roomId)).isInstanceOf(MediaUnavailableException.class);
    }

}
