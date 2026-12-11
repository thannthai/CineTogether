package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.Concurrently;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;

// The sweeper against the operations that race it for the same room (watch-party.md §7.2: "leave, reconnect, transfer, and expiry race"):
// the room lock serializes them, so only one Host assignment commits and an ending happens once.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomSweeperConcurrencyTests {

    private static final int ROUNDS = 10;

    @Autowired
    private RoomSweeper sweeper;

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    private Map<String, Object> roomRow(UUID roomId) {
        return jdbc.sql("SELECT status, host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query().singleRow();
    }

    private String memberStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", roomId)
                .param("user", userId).query(String.class).single();
    }

    // The Host's reservation has run out; two connected members remain. The sweeper replaces the Host while one of them leaves. Whichever
    // goes first, the end is the same: the room has one Host, the member who stayed.
    @Test
    void theSweeperAndALeaveLeaveExactlyOneHost() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.member(roomId, host, "DISCONNECTED", "-1 second");
            UUID leaver = fixtures.user("Lan");
            UUID stayer = fixtures.user("Ana");
            fixtures.connectedMember(roomId, leaver, UUID.randomUUID());
            fixtures.connectedMember(roomId, stayer, UUID.randomUUID());

            Concurrently.runAllAtOnce(List.of(() -> {
                sweeper.process(roomId);
                return "swept";
            }, () -> rooms.leave(leaver, roomId)));

            assertThat(roomRow(roomId)).as("round %d", round).containsEntry("status", "ACTIVE").containsEntry("host_user_id", stayer);
            assertThat(memberStatus(roomId, leaver)).isEqualTo("LEFT");
            assertThat(memberStatus(roomId, host)).isEqualTo("EXPIRED");
        }
    }

    // A reservation ran out and its owner tries to come back in the same moment as the sweeper looks at the room. The frame expires it
    // before anything else is decided, so the member is refused whoever comes first, and never ends up expired and connected at once.
    @Test
    void aMemberWhoseReservationRanOutCannotSlipBackInAgainstTheSweeper() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.connectedMember(roomId, host, UUID.randomUUID());
            UUID late = fixtures.user("Lan");
            fixtures.member(roomId, late, "DISCONNECTED", "-1 second");

            List<Object> results = Concurrently.runAllAtOnce(List.of(() -> {
                sweeper.process(roomId);
                return "swept";
            }, () -> rooms.attach(late, roomId, UUID.randomUUID())));

            assertThat(results.get(1)).as("round %d", round).isInstanceOf(MembershipRequiredException.class);
            assertThat(memberStatus(roomId, late)).isEqualTo("EXPIRED");
            assertThat(roomRow(roomId)).containsEntry("host_user_id", host);
        }
    }

    // The Host comes back in time while the sweeper releases another member's expired seat: the Host stays the Host with one connection.
    @Test
    void aHostReconnectingDuringASweepKeepsTheRoom() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");
            UUID viewer = fixtures.user("Lan");
            fixtures.connectedMember(roomId, viewer, UUID.randomUUID());
            UUID gone = fixtures.user("Ana");
            fixtures.member(roomId, gone, "DISCONNECTED", "-1 second");
            UUID connection = UUID.randomUUID();

            Concurrently.runAllAtOnce(List.of(() -> {
                sweeper.process(roomId);
                return "swept";
            }, () -> rooms.attach(host, roomId, connection)));

            assertThat(roomRow(roomId)).as("round %d", round).containsEntry("host_user_id", host);
            assertThat(memberStatus(roomId, host)).isEqualTo("CONNECTED");
            assertThat(memberStatus(roomId, gone)).isEqualTo("EXPIRED");
        }
    }

    // Two backend instances overlap for a moment during a deploy, so two sweeps may take the same room: it ends once, and it is announced once.
    @Test
    void severalSweepsOfTheSameRoomEndItOnlyOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            applicationEvents.clear();
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).createdAgo("5 hours").expiresIn("-1 minute").insert();
            List<Callable<Object>> sweeps = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                sweeps.add(() -> {
                    sweeper.process(roomId);
                    return "swept";
                });
            }

            Concurrently.runAllAtOnce(sweeps);

            assertThat(roomRow(roomId)).containsEntry("status", "ENDED");
            assertThat(applicationEvents.stream(RoomEvent.RoomEnded.class).filter(event -> event.roomId().equals(roomId)).count())
                    .as("announcements of the ending, round %d", round).isEqualTo(1);
        }
    }

}
