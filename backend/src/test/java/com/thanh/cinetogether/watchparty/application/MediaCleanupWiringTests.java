package com.thanh.cinetogether.watchparty.application;

import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// The real operations really take people out of the call: a kick and the Host ending the room reach the media server through the events.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MediaCleanupWiringTests {

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private MediaProvider media;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    @Test
    void aKickedMemberIsRemovedFromTheCall() {
        UUID host = fixtures.user("Minh");
        UUID guest = fixtures.user("Lan");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID guestMembership = fixtures.connectedMember(roomId, guest, UUID.randomUUID());

        rooms.kick(host, roomId, guestMembership);

        verify(media, timeout(3000)).removeParticipant(roomId, guest);
    }

    @Test
    void aMemberWhoLeavesIsRemovedFromTheCall() {
        UUID host = fixtures.user("Minh");
        UUID guest = fixtures.user("Lan");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        fixtures.connectedMember(roomId, guest, UUID.randomUUID());

        rooms.leave(guest, roomId);

        verify(media, timeout(3000)).removeParticipant(roomId, guest);
    }

    @Test
    void aRoomTheHostEndsHasItsCallClosed() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        rooms.end(host, roomId);

        verify(media, timeout(3000)).closeRoom(roomId);
    }

}
