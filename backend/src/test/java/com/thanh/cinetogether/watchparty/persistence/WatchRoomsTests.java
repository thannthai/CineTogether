package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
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
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// Mapping of watch_rooms (docs/design/database.md §3.2), read back with plain SQL so the real columns are checked.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class WatchRoomsTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");

    @Autowired
    private WatchRooms watchRooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", id).update();
        return id;
    }

    private String text(String column, UUID roomId) {
        return jdbc.sql("SELECT " + column + " FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(String.class).single();
    }

    private Instant instant(String column, UUID roomId) {
        return jdbc.sql("SELECT " + column + " FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(OffsetDateTime.class).single().toInstant();
    }

    @Test
    void aNewRoomIsSavedActiveWithItsHostAndDeadlines() {
        UUID hostId = insertUser();
        UUID roomId = UUID.randomUUID();
        String inviteCode = InviteCodes.secure().next();

        watchRooms.saveAndFlush(WatchRoom.create(roomId, inviteCode, Visibility.PUBLIC, hostId, NOW, RoomPolicy.standard()));

        assertThat(text("status", roomId)).isEqualTo("ACTIVE");
        assertThat(text("visibility", roomId)).isEqualTo("PUBLIC");
        assertThat(text("invite_code", roomId)).isEqualTo(inviteCode);
        assertThat(text("host_user_id::text", roomId)).isEqualTo(hostId.toString());
        assertThat(instant("created_at", roomId)).isEqualTo(NOW);
        assertThat(instant("expires_at", roomId)).isEqualTo(NOW.plus(Duration.ofHours(4)));
    }

    // Nobody has connected yet, so the empty-room clock starts at creation (watch-party.md §3).
    @Test
    void aNewRoomStartsItsEmptyClockAtCreationAndHasNotEnded() {
        UUID roomId = UUID.randomUUID();

        watchRooms.saveAndFlush(WatchRoom.create(roomId, InviteCodes.secure().next(), Visibility.PRIVATE,
                insertUser(), NOW, RoomPolicy.standard()));

        assertThat(instant("empty_since", roomId)).isEqualTo(NOW);
        assertThat(jdbc.sql("SELECT ended_at IS NULL AND end_reason IS NULL FROM watch_rooms WHERE id = :id")
                .param("id", roomId).query(Boolean.class).single()).isTrue();
    }


    @Test
    void aRoomIsFoundByItsInviteCode() {
        UUID roomId = UUID.randomUUID();
        String inviteCode = InviteCodes.secure().next();
        watchRooms.saveAndFlush(WatchRoom.create(roomId, inviteCode, Visibility.PRIVATE, insertUser(), NOW, RoomPolicy.standard()));

        assertThat(watchRooms.findByInviteCode(inviteCode)).hasValueSatisfying(room -> assertThat(room.getId()).isEqualTo(roomId));
    }

    @Test
    void anUnknownInviteCodeFindsNoRoom() {
        assertThat(watchRooms.findByInviteCode("no-such-code")).isEmpty();
    }

}
