package com.thanh.cinetogether.watchparty.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.catalog.MovieSelectionCheck.Result;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// Creating a room (docs/design/api.md §2.3 A, watch-party.md §7.4): three rows in one transaction, the movie checked before.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomsTests {

    @Autowired
    private Rooms rooms;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    @BeforeEach
    void everyMovieIsValidUnlessATestSaysOtherwise() {
        given(selectionCheck.check(any(), any(), any())).willReturn(Result.VALID);
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", id).update();
        return id;
    }

    private int count(String sql, UUID hostId) {
        return jdbc.sql(sql).param("host", hostId).query(Integer.class).single();
    }

    @Test
    void creatingARoomWritesTheRoomTheCreatorsReservedSeatAndTheFirstPlaybackState() {
        UUID hostId = insertUser();

        CreatedRoom created = rooms.create(hostId, Visibility.PUBLIC, null);

        assertThat(jdbc.sql("SELECT status || ',' || visibility || ',' || host_user_id FROM watch_rooms WHERE id = :id")
                .param("id", created.roomId()).query(String.class).single())
                .isEqualTo("ACTIVE,PUBLIC," + hostId);
        assertThat(jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :id AND user_id = :host")
                .param("id", created.roomId()).param("host", hostId).query(String.class).single())
                .isEqualTo("DISCONNECTED");
        assertThat(jdbc.sql("SELECT reconnect_deadline_at - joined_at = interval '30 seconds' FROM room_memberships "
                + "WHERE room_id = :id").param("id", created.roomId()).query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT status || ',' || position_ms || ',' || version FROM room_playback_states "
                + "WHERE room_id = :id").param("id", created.roomId()).query(String.class).single())
                .isEqualTo("PAUSED,0,0");
    }

    @Test
    void theResultCarriesTheRoomIdTheInviteCodeAndWhenTheRoomExpires() {
        UUID hostId = insertUser();

        CreatedRoom created = rooms.create(hostId, Visibility.PRIVATE, null);

        assertThat(created.visibility()).isEqualTo(Visibility.PRIVATE);
        assertThat(created.inviteCode()).isNotBlank();
        assertThat(jdbc.sql("SELECT invite_code FROM watch_rooms WHERE id = :id").param("id", created.roomId())
                .query(String.class).single()).isEqualTo(created.inviteCode());
        Instant expiresInDatabase = jdbc.sql("SELECT expires_at FROM watch_rooms WHERE id = :id")
                .param("id", created.roomId()).query(OffsetDateTime.class).single().toInstant();
        assertThat(created.expiresAt()).isCloseTo(expiresInDatabase, within(1, ChronoUnit.MILLIS));
    }

    @Test
    void aChosenMovieIsKeptAndTheRoomStillStartsPaused() {
        UUID hostId = insertUser();

        CreatedRoom created = rooms.create(hostId, Visibility.PRIVATE, new MovieSelection("kkphim", "movie-1", "tap-1"));

        assertThat(jdbc.sql("SELECT provider_key || ',' || movie_external_id || ',' || episode_external_id || ',' || status "
                + "FROM room_playback_states WHERE room_id = :id").param("id", created.roomId())
                .query(String.class).single()).isEqualTo("kkphim,movie-1,tap-1,PAUSED");
    }

    @Test
    void anInvalidSelectionIsRefusedAndNothingIsWritten() {
        UUID hostId = insertUser();
        given(selectionCheck.check("kkphim", "missing", null)).willReturn(Result.MOVIE_NOT_FOUND);

        assertThatThrownBy(() -> rooms.create(hostId, Visibility.PRIVATE, new MovieSelection("kkphim", "missing", null)))
                .isInstanceOf(InvalidSelectionException.class);

        assertThat(count("SELECT count(*) FROM watch_rooms WHERE host_user_id = :host", hostId)).isZero();
        assertThat(count("SELECT count(*) FROM room_memberships WHERE user_id = :host", hostId)).isZero();
    }

    // The provider key is too long for its column, so the third insert fails: the first two must be undone with it.
    @Test
    void aFailureWhileWritingUndoesEveryRow() {
        UUID hostId = insertUser();
        MovieSelection tooLong = new MovieSelection("p".repeat(60), "movie-1", null);

        assertThatThrownBy(() -> rooms.create(hostId, Visibility.PRIVATE, tooLong))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(count("SELECT count(*) FROM watch_rooms WHERE host_user_id = :host", hostId)).isZero();
        assertThat(count("SELECT count(*) FROM room_memberships WHERE user_id = :host", hostId)).isZero();
    }

}
