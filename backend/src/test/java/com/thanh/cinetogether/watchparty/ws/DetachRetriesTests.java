package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.application.Rooms;

// A connection that closed while the database hiccuped must not leave its member CONNECTED for ever: the release is remembered and tried again
// until it works (it is safe to repeat: only the member's current connection is ever released). Only connections this instance saw are
// remembered, so a member connected to another instance is never touched.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class DetachRetriesTests {

    @Autowired
    private DetachRetries retries;

    @MockitoSpyBean
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
        retries.retry(Instant.now().plus(Duration.ofDays(1)));
    }

    private String status(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", roomId)
                .param("user", userId).query(String.class).single();
    }

    private record Connected(UUID roomId, UUID user, UUID connection) {
    }

    private Connected aConnectedMember() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);
        return new Connected(roomId, host, connection);
    }

    @Test
    void aReleaseThatWasRememberedIsDoneOnTheNextTry() {
        Connected member = aConnectedMember();
        retries.remember(member.user(), member.roomId(), member.connection());

        retries.retry(Instant.now());

        assertThat(status(member.roomId(), member.user())).isEqualTo("DISCONNECTED");
        assertThat(retries.pending()).isZero();
    }

    @Test
    void aReleaseThatFailsAgainStaysRememberedUntilItWorks() {
        Connected member = aConnectedMember();
        doThrow(new IllegalStateException("db hiccup")).doThrow(new IllegalStateException("db hiccup")).doCallRealMethod()
                .when(rooms).detach(any(), any(), any());
        retries.remember(member.user(), member.roomId(), member.connection());

        retries.retry(Instant.now());
        retries.retry(Instant.now());
        assertThat(status(member.roomId(), member.user())).isEqualTo("CONNECTED");
        assertThat(retries.pending()).isEqualTo(1);

        retries.retry(Instant.now());
        assertThat(status(member.roomId(), member.user())).isEqualTo("DISCONNECTED");
        assertThat(retries.pending()).isZero();
    }

    // The member came back on another connection meanwhile: the old one is no longer theirs, so nothing is released.
    @Test
    void aMemberWhoConnectedAgainIsLeftAlone() {
        Connected member = aConnectedMember();
        jdbc.sql("UPDATE room_memberships SET connection_id = :new WHERE room_id = :room AND user_id = :user")
                .param("new", UUID.randomUUID()).param("room", member.roomId()).param("user", member.user()).update();
        retries.remember(member.user(), member.roomId(), member.connection());

        retries.retry(Instant.now());

        assertThat(status(member.roomId(), member.user())).isEqualTo("CONNECTED");
        assertThat(retries.pending()).isZero();
    }

    @Test
    void aReleaseThatKeepsFailingIsGivenUpAfterAnHour() {
        Connected member = aConnectedMember();
        // Every try fails, so only giving up can empty the list.
        doThrow(new IllegalStateException("db down")).when(rooms).detach(any(), any(), any());
        retries.remember(member.user(), member.roomId(), member.connection());

        retries.retry(Instant.now().plus(Duration.ofMinutes(30)));
        assertThat(retries.pending()).isEqualTo(1);

        retries.retry(Instant.now().plus(Duration.ofMinutes(61)));
        assertThat(retries.pending()).isZero();
    }

    @Test
    void whatIsRememberedHasALimit() {
        for (int i = 0; i < DetachRetries.LIMIT + 5; i++) {
            retries.remember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        }

        assertThat(retries.pending()).isEqualTo(DetachRetries.LIMIT);
    }

}
