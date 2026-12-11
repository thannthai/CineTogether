package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.watchparty.Concurrently;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand.Action;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.playback.StalePlaybackVersionException;

// Connections and commands at the same moment (docs/design/watch-party.md §5.3, §7.2, §7.4: "only one Host assignment commits", "a late
// disconnect must not mark the new connection as lost", "only one playback command per version"). The room lock lines them up.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsRealtimeConcurrencyTests {

    private static final int ROUNDS = 10;

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.VALID);
    }

    private Map<String, Object> memberRow(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status, connection_id FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query().singleRow();
    }

    // Several users attach to a room that awaits a Host at once. Whoever is first becomes the Host; the others find a Host already, so
    // exactly one snapshot says "you are the Host". Without the lock several would see the room awaiting a Host and all take it.
    @Test
    void ofManyMembersAttachingTogetherToARoomAwaitingAHostExactlyOneBecomesTheHost() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID roomId = fixtures.room("PUBLIC", null).insert();
            List<UUID> users = new ArrayList<>();
            List<Callable<Object>> attaches = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                UUID user = fixtures.user("User" + i);
                fixtures.member(roomId, user, "DISCONNECTED", "20 seconds");
                users.add(user);
                attaches.add(() -> rooms.attach(user, roomId, UUID.randomUUID()));
            }

            List<Object> results = Concurrently.runAllAtOnce(attaches);

            assertThat(results).as("all attached, round %d", round).allMatch(AttachedConnection.class::isInstance);
            long hostsSeen = 0;
            for (int i = 0; i < users.size(); i++) {
                AttachedConnection attached = (AttachedConnection) results.get(i);
                if (users.get(i).equals(attached.snapshot().room().hostUserId())) {
                    hostsSeen++;
                }
            }
            assertThat(hostsSeen).as("snapshots that name their own user the Host, round %d", round).isEqualTo(1);
            UUID host = jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", roomId).query(UUID.class).single();
            assertThat(users).as("the Host is one of them, round %d", round).contains(host);
        }
    }

    // One member opens the room on several devices at once. Each attachment replaces the one before it: in the end exactly one connection
    // is the member's, the one that nobody replaced, and there is still a single membership.
    @Test
    void aMemberAttachingFromSeveralDevicesAtOnceEndsWithExactlyOneConnection() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");
            List<UUID> connections = new ArrayList<>();
            List<Callable<Object>> attaches = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                UUID connection = UUID.randomUUID();
                connections.add(connection);
                attaches.add(() -> rooms.attach(host, roomId, connection));
            }

            List<Object> results = Concurrently.runAllAtOnce(attaches);

            assertThat(results).as("all attached, round %d", round).allMatch(AttachedConnection.class::isInstance);
            Set<UUID> replaced = results.stream().map(result -> ((AttachedConnection) result).replacedConnectionId())
                    .filter(id -> id != null).collect(Collectors.toSet());
            Set<UUID> survivors = connections.stream().filter(id -> !replaced.contains(id)).collect(Collectors.toSet());
            assertThat(survivors).as("one connection nobody replaced, round %d", round).hasSize(1);
            assertThat(memberRow(roomId, host)).containsEntry("status", "CONNECTED").containsEntry("connection_id", survivors.iterator().next());
            assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room").param("room", roomId)
                    .query(Integer.class).single()).isEqualTo(1);
        }
    }

    // The old device closes while the new one attaches. Whichever the lock lets in first, the member ends CONNECTED through the new
    // connection: the "closed" of the old one never wins over the new one. Without the lock the old "closed" could be written after
    // the new attachment and leave a member who is online marked as lost.
    @Test
    void theCloseOfTheOldConnectionRacingTheNewOneNeverLeavesTheMemberDisconnected() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).insert();
            UUID oldConnection = UUID.randomUUID();
            UUID newConnection = UUID.randomUUID();
            fixtures.connectedMember(roomId, host, oldConnection);

            Concurrently.runAllAtOnce(List.of(
                    () -> {
                        rooms.detach(host, roomId, oldConnection);
                        return "closed";
                    },
                    () -> rooms.attach(host, roomId, newConnection)));

            assertThat(memberRow(roomId, host)).as("round %d", round).containsEntry("status", "CONNECTED")
                    .containsEntry("connection_id", newConnection);
        }
    }

    // The Host's client sends two commands that both believe the version is 3. One is accepted and takes the version to 4; the other
    // finds version 4 and is refused. Without the lock both would be accepted and the version would not be raised "exactly once".
    @Test
    void twoCommandsForTheSameVersionAtOnceAcceptOnlyOne() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", null).playback("PAUSED", 0, 3, "0 seconds").insert();
            UUID connection = UUID.randomUUID();
            fixtures.connectedMember(roomId, host, connection);

            List<Object> results = Concurrently.runAllAtOnce(List.of(
                    () -> rooms.playbackCommand(host, roomId, connection, new PlaybackCommand(Action.PLAY, 3, null, null)),
                    () -> rooms.playbackCommand(host, roomId, connection, new PlaybackCommand(Action.SEEK, 3, null, 60_000L))));

            assertThat(results.stream().filter(PlaybackState.class::isInstance)).as("accepted, round %d", round).hasSize(1);
            assertThat(results.stream().filter(StalePlaybackVersionException.class::isInstance)).as("refused, round %d", round).hasSize(1);
            assertThat(jdbc.sql("SELECT version FROM room_playback_states WHERE room_id = :id").param("id", roomId)
                    .query(Long.class).single()).as("version, round %d", round).isEqualTo(4L);
        }
    }

    // The Host reloads: the old connection's "closed" and the new connection's attach arrive together. Either order ends with the Host
    // connected through the new connection, and the playback either untouched (the attach came first, so the close was not the current
    // connection's) or paused once (the close came first); never anything else.
    @Test
    void aHostWhoReloadsEndsConnectedAndThePlaybackIsEitherUntouchedOrPausedOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID host = fixtures.user("Minh");
            UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PLAYING", 5_000, 3, "10 seconds").insert();
            UUID oldConnection = UUID.randomUUID();
            UUID newConnection = UUID.randomUUID();
            fixtures.connectedMember(roomId, host, oldConnection);

            Concurrently.runAllAtOnce(List.of(() -> {
                rooms.detach(host, roomId, oldConnection);
                return "closed";
            }, () -> rooms.attach(host, roomId, newConnection)));

            assertThat(memberRow(roomId, host)).as("round %d", round).containsEntry("status", "CONNECTED").containsEntry("connection_id", newConnection);
            Map<String, Object> playback = jdbc.sql("SELECT status, version FROM room_playback_states WHERE room_id = :id").param("id", roomId).query().singleRow();
            assertThat(List.of(playback.get("status") + ":" + playback.get("version"))).as("round %d", round).containsAnyOf("PLAYING:3", "PAUSED:4");
        }
    }

}
