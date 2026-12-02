package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// Mapping of room_playback_states (docs/design/database.md §3.4), read back with plain SQL.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomPlaybackStatesTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");

    @Autowired
    private RoomPlaybackStates states;

    @Autowired
    private WatchRooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertRoom() {
        UUID userId = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", userId).update();
        UUID roomId = UUID.randomUUID();
        rooms.saveAndFlush(WatchRoom.create(roomId, InviteCodes.secure().next(), Visibility.PRIVATE, userId, NOW,
                RoomPolicy.standard()));
        return roomId;
    }

    private String text(String column, UUID roomId) {
        return jdbc.sql("SELECT " + column + " FROM room_playback_states WHERE room_id = :id").param("id", roomId)
                .query(String.class).optional().orElse(null);
    }

    private long number(String column, UUID roomId) {
        return jdbc.sql("SELECT " + column + " FROM room_playback_states WHERE room_id = :id").param("id", roomId)
                .query(Long.class).single();
    }

    @Test
    void aNewRoomStartsPausedAtZeroWithNoMovie() {
        UUID roomId = insertRoom();

        states.saveAndFlush(RoomPlaybackState.initial(roomId, NOW, null));

        assertThat(text("status", roomId)).isEqualTo("PAUSED");
        assertThat(number("position_ms", roomId)).isZero();
        assertThat(number("version", roomId)).isZero();
        assertThat(jdbc.sql("SELECT reference_at FROM room_playback_states WHERE room_id = :id").param("id", roomId)
                .query(OffsetDateTime.class).single().toInstant()).isEqualTo(NOW);
        assertThat(text("provider_key", roomId)).isNull();
        assertThat(text("movie_external_id", roomId)).isNull();
        assertThat(text("episode_external_id", roomId)).isNull();
    }

    // Choosing a movie at creation does not start it: it waits, paused at zero, for the Host.
    @Test
    void anInitialSelectionIsKeptAndStillStartsPausedAtZero() {
        UUID roomId = insertRoom();

        states.saveAndFlush(RoomPlaybackState.initial(roomId, NOW, new MovieSelection("kkphim", "movie-123", "ep-01")));

        assertThat(text("provider_key", roomId)).isEqualTo("kkphim");
        assertThat(text("movie_external_id", roomId)).isEqualTo("movie-123");
        assertThat(text("episode_external_id", roomId)).isEqualTo("ep-01");
        assertThat(text("status", roomId)).isEqualTo("PAUSED");
        assertThat(number("position_ms", roomId)).isZero();
        assertThat(number("version", roomId)).isZero();
    }

    // A movie without an episode (a single film) is a valid selection.
    @Test
    void aSelectionWithoutAnEpisodeLeavesTheEpisodeEmpty() {
        UUID roomId = insertRoom();

        states.saveAndFlush(RoomPlaybackState.initial(roomId, NOW, new MovieSelection("kkphim", "film-9", null)));

        assertThat(text("movie_external_id", roomId)).isEqualTo("film-9");
        assertThat(text("episode_external_id", roomId)).isNull();
    }

}
