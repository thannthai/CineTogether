package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.watchparty.RoomFixtures;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidPlaybackCommandException;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand.Action;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;
import com.thanh.cinetogether.watchparty.domain.playback.StalePlaybackVersionException;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.SelectionCheckUnavailableException;
import com.thanh.cinetogether.watchparty.domain.room.SessionReplacedException;

// The Host changes the shared playback (api.md §3.3, watch-party.md §6.2). The rules of each action are tested in PlaybackRulesTests; here
// the permission (connected Host, over the member's current connection), the saving, and what is told afterwards.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@RecordApplicationEvents
class RoomsPlaybackCommandTests {

    private static final MovieSelection MOVIE = new MovieSelection("kkphim", "movie-1", "ep-1");

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.VALID);
    }

    // A room with a connected Host (connection returned) and a paused playback of MOVIE at version 3.
    private record Setup(UUID roomId, UUID host, UUID connection) {
    }

    private Setup roomWithAConnectedHost() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", "ep-1").playback("PAUSED", 5_000, 3, "0 seconds").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);
        return new Setup(roomId, host, connection);
    }

    private Map<String, Object> playbackRow(UUID roomId) {
        return jdbc.sql("SELECT movie_external_id, episode_external_id, status, position_ms, version FROM room_playback_states WHERE room_id = :id")
                .param("id", roomId).query().singleRow();
    }

    private static PlaybackCommand command(Action action, long expectedVersion) {
        return new PlaybackCommand(action, expectedVersion, null, null);
    }

    @Test
    void theConnectedHostCanPlayAndTheVersionGoesUpByOne() {
        Setup room = roomWithAConnectedHost();

        PlaybackState state = rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 3));

        assertThat(state.status()).isEqualTo(PlaybackStatus.PLAYING);
        assertThat(state.version()).isEqualTo(4);
        assertThat(playbackRow(room.roomId())).containsEntry("status", "PLAYING").containsEntry("version", 4L).containsEntry("position_ms", 5_000L);
    }

    @Test
    void pausingKeepsThePlaceThePlaybackHadReached() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", null).playback("PLAYING", 10_000, 6, "30 seconds").insert();
        UUID connection = UUID.randomUUID();
        fixtures.connectedMember(roomId, host, connection);

        PlaybackState state = rooms.playbackCommand(host, roomId, connection, command(Action.PAUSE, 6));

        assertThat(state.status()).isEqualTo(PlaybackStatus.PAUSED);
        // Ten seconds in when it was set, thirty seconds playing since: about forty seconds in.
        assertThat(state.positionMs()).isBetween(39_000L, 45_000L);
        assertThat(playbackRow(roomId)).containsEntry("status", "PAUSED").containsEntry("version", 7L);
    }

    @Test
    void seekMovesThePosition() {
        Setup room = roomWithAConnectedHost();

        rooms.playbackCommand(room.host(), room.roomId(), room.connection(), new PlaybackCommand(Action.SEEK, 3, null, 90_000L));

        assertThat(playbackRow(room.roomId())).containsEntry("position_ms", 90_000L).containsEntry("version", 4L);
    }

    @Test
    void selectChangesTheMovieAndStartsPausedAtTheBeginning() {
        Setup room = roomWithAConnectedHost();
        MovieSelection other = new MovieSelection("kkphim", "movie-2", null);

        PlaybackState state = rooms.playbackCommand(room.host(), room.roomId(), room.connection(),
                new PlaybackCommand(Action.SELECT, 3, other, null));

        assertThat(state.selection()).isEqualTo(other);
        assertThat(playbackRow(room.roomId())).containsEntry("movie_external_id", "movie-2").containsEntry("episode_external_id", null)
                .containsEntry("status", "PAUSED").containsEntry("position_ms", 0L).containsEntry("version", 4L);
    }

    // ---- who may ----

    @Test
    void aMemberWhoIsNotTheHostCannotChangeThePlayback() {
        Setup room = roomWithAConnectedHost();
        UUID member = fixtures.user("Lan");
        UUID memberConnection = UUID.randomUUID();
        fixtures.connectedMember(room.roomId(), member, memberConnection);

        assertThatThrownBy(() -> rooms.playbackCommand(member, room.roomId(), memberConnection, command(Action.PLAY, 3)))
                .isInstanceOf(HostOnlyException.class);

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PAUSED").containsEntry("version", 3L);
    }

    // The Host's place is not enough: they must be connected, or a device that is gone could still steer the room.
    @Test
    void aHostWhoIsOnlyReservedCannotChangeThePlayback() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).selection("kkphim", "movie-1", null).insert();
        fixtures.member(roomId, host, "DISCONNECTED", "20 seconds");

        assertThatThrownBy(() -> rooms.playbackCommand(host, roomId, UUID.randomUUID(), command(Action.PLAY, 0)))
                .isInstanceOf(HostOnlyException.class);
    }

    // The Host opened the room on a second device: a command from the first one, now replaced, must not get through.
    @Test
    void aReplacedConnectionOfTheHostCannotChangeThePlayback() {
        Setup room = roomWithAConnectedHost();
        UUID newConnection = UUID.randomUUID();
        rooms.attach(room.host(), room.roomId(), newConnection);

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 3)))
                .isInstanceOf(SessionReplacedException.class);
        assertThat(playbackRow(room.roomId())).containsEntry("version", 3L);

        // The new connection is the one that counts.
        rooms.playbackCommand(room.host(), room.roomId(), newConnection, command(Action.PLAY, 3));
        assertThat(playbackRow(room.roomId())).containsEntry("version", 4L);
    }

    @Test
    void aStrangerCannotChangeThePlayback() {
        Setup room = roomWithAConnectedHost();

        assertThatThrownBy(() -> rooms.playbackCommand(fixtures.user("Stranger"), room.roomId(), UUID.randomUUID(), command(Action.PLAY, 3)))
                .isInstanceOf(MembershipRequiredException.class);
    }

    // ---- the version and the rules ----

    @Test
    void aStaleCommandIsRefusedAndNothingChanges() {
        Setup room = roomWithAConnectedHost();

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 2)))
                .isInstanceOfSatisfying(StalePlaybackVersionException.class, e -> assertThat(e.getCurrentVersion()).isEqualTo(3));

        assertThat(playbackRow(room.roomId())).containsEntry("status", "PAUSED").containsEntry("version", 3L);
    }

    @Test
    void aCommandThatMakesNoSenseIsRefusedAndNothingChanges() {
        Setup room = roomWithAConnectedHost();

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(),
                new PlaybackCommand(Action.SEEK, 3, null, -1L))).isInstanceOf(InvalidPlaybackCommandException.class);

        assertThat(playbackRow(room.roomId())).containsEntry("version", 3L);
    }

    // ---- the movie chosen by SELECT ----

    @Test
    void aMovieThatDoesNotExistCannotBeSelected() {
        Setup room = roomWithAConnectedHost();
        given(selectionCheck.check(any(), any(), any())).willReturn(MovieSelectionCheck.Result.MOVIE_NOT_FOUND);

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(),
                new PlaybackCommand(Action.SELECT, 3, new MovieSelection("kkphim", "nope", null), null)))
                .isInstanceOf(InvalidSelectionException.class);

        assertThat(playbackRow(room.roomId())).containsEntry("movie_external_id", "movie-1").containsEntry("version", 3L);
    }

    // A provider that cannot be asked is not "no such movie": it is told apart, and nothing is changed.
    @Test
    void aProviderThatCannotBeAskedIsToldApart() {
        Setup room = roomWithAConnectedHost();
        given(selectionCheck.check(any(), any(), any())).willThrow(new IllegalStateException("provider down"));

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(),
                new PlaybackCommand(Action.SELECT, 3, MOVIE, null))).isInstanceOf(SelectionCheckUnavailableException.class);

        assertThat(playbackRow(room.roomId())).containsEntry("version", 3L);
    }

    // The other commands do not touch the provider at all.
    @Test
    void onlySelectAsksTheProvider() {
        Setup room = roomWithAConnectedHost();
        given(selectionCheck.check(any(), any(), any())).willThrow(new IllegalStateException("must not be called"));

        rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 3));

        assertThat(playbackRow(room.roomId())).containsEntry("version", 4L);
    }

    // ---- the room ----

    @Test
    void anEndedRoomRefusesCommands() {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(roomId, host, "LEFT", null);

        assertThatThrownBy(() -> rooms.playbackCommand(host, roomId, UUID.randomUUID(), command(Action.PLAY, 0)))
                .isInstanceOf(RoomEndedException.class);
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThatThrownBy(() -> rooms.playbackCommand(fixtures.user("Anyone"), UUID.randomUUID(), UUID.randomUUID(), command(Action.PLAY, 0)))
                .isInstanceOf(RoomNotFoundException.class);
    }

    // ---- what is told afterwards ----

    @Test
    void anAcceptedCommandIsAnnouncedWithTheNewState() {
        Setup room = roomWithAConnectedHost();

        PlaybackState state = rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 3));

        assertThat(applicationEvents.stream(RoomEvent.PlaybackUpdated.class)).containsExactly(new RoomEvent.PlaybackUpdated(room.roomId(), state));
    }

    @Test
    void aRefusedCommandAnnouncesNothing() {
        Setup room = roomWithAConnectedHost();

        assertThatThrownBy(() -> rooms.playbackCommand(room.host(), room.roomId(), room.connection(), command(Action.PLAY, 99)));

        assertThat(applicationEvents.stream(RoomEvent.class)).isEmpty();
    }

}
