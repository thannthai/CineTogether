package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;

// Who may join the call of a room: anybody who holds a seat in an active room, nobody else. The token itself is tested with the adapter.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomMediaTests {

    @Autowired
    private RoomMedia roomMedia;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    @Test
    void aConnectedMemberGetsATokenForThatRoomAndForThemselves() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        MediaAccess access = roomMedia.join(host, roomId);

        assertThat(access.url()).isEqualTo("wss://media.test.invalid");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(access.token().split("\\.")[1]));
        assertThat(payload).contains("\"sub\":\"" + host + "\"").contains("\"room\":\"" + roomId + "\"").contains("\"name\":\"Minh\"");
    }

    // A seat that is only reserved (joined over REST, not yet connected, or connection lost) is not a place in the call: whoever only holds
    // a reservation could otherwise watch and listen without ever being in the room, and stay after the reservation ran out.
    @Test
    void aMemberWhoOnlyHoldsAReservedSeatGetsNoToken() {
        UUID host = fixtures.user("Minh");
        UUID guest = fixtures.user("Lan");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        fixtures.member(roomId, guest, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> roomMedia.join(guest, roomId)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aStrangerGetsNoToken() {
        UUID host = fixtures.user("Minh");
        UUID stranger = fixtures.user("Khách");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThatThrownBy(() -> roomMedia.join(stranger, roomId)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aMemberOfAnotherRoomGetsNoTokenForThisOne() {
        UUID host = fixtures.user("Minh");
        UUID other = fixtures.user("Lan");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        UUID otherRoom = fixtures.room("PRIVATE", other).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        fixtures.connectedMember(otherRoom, other, UUID.randomUUID());

        assertThatThrownBy(() -> roomMedia.join(other, roomId)).isInstanceOf(MembershipRequiredException.class);
    }

    @Test
    void aRemovedMemberAFormerMemberAndALapsedReservationGetNoToken() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID removed = fixtures.user("A");
        UUID left = fixtures.user("B");
        UUID lapsed = fixtures.user("C");
        fixtures.member(roomId, removed, "REMOVED", null);
        fixtures.member(roomId, left, "LEFT", null);
        fixtures.member(roomId, lapsed, "DISCONNECTED", "-5 seconds");

        for (UUID user : new UUID[] {removed, left, lapsed}) {
            assertThatThrownBy(() -> roomMedia.join(user, roomId)).isInstanceOf(MembershipRequiredException.class);
        }
    }

    @Test
    void aRoomThatEndedGivesNoToken() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(roomId, host, "LEFT", null);

        assertThatThrownBy(() -> roomMedia.join(host, roomId)).isInstanceOf(RoomEndedException.class);
    }

    @Test
    void aRoomPastItsDeadlineGivesNoToken() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).expiresIn("-1 minute").insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());

        assertThatThrownBy(() -> roomMedia.join(host, roomId)).isInstanceOf(RoomEndedException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> roomMedia.join(UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(RoomNotFoundException.class);
    }

}
