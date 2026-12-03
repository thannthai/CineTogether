package com.thanh.cinetogether.watchparty.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

// Mapping of room_memberships (docs/design/database.md §3.3), read back with plain SQL.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class RoomMembershipsTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");
    private static final RoomPolicy POLICY = RoomPolicy.standard();

    @Autowired
    private RoomMemberships memberships;

    @Autowired
    private WatchRooms rooms;

    @Autowired
    private JdbcClient jdbc;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    private UUID insertRoom(UUID hostId) {
        UUID id = UUID.randomUUID();
        rooms.saveAndFlush(WatchRoom.create(id, InviteCodes.secure().next(), Visibility.PRIVATE, hostId, NOW, POLICY));
        return id;
    }

    private String text(String column, UUID membershipId) {
        return jdbc.sql("SELECT " + column + " FROM room_memberships WHERE id = :id").param("id", membershipId)
                .query(String.class).single();
    }

    private Instant instant(String column, UUID membershipId) {
        return jdbc.sql("SELECT " + column + " FROM room_memberships WHERE id = :id").param("id", membershipId)
                .query(OffsetDateTime.class).single().toInstant();
    }

    @Test
    void aReservedMembershipIsSavedAsDisconnectedWithAThirtySecondDeadline() {
        UUID userId = insertUser();
        UUID roomId = insertRoom(userId);
        UUID membershipId = UUID.randomUUID();

        memberships.saveAndFlush(RoomMembership.reserve(membershipId, roomId, userId, NOW, POLICY));

        assertThat(text("status", membershipId)).isEqualTo("DISCONNECTED");
        assertThat(text("room_id::text", membershipId)).isEqualTo(roomId.toString());
        assertThat(text("user_id::text", membershipId)).isEqualTo(userId.toString());
        assertThat(instant("joined_at", membershipId)).isEqualTo(NOW);
        assertThat(instant("status_changed_at", membershipId)).isEqualTo(NOW);
        assertThat(instant("reconnect_deadline_at", membershipId)).isEqualTo(NOW.plusSeconds(30));
        assertThat(jdbc.sql("SELECT connection_id IS NULL FROM room_memberships WHERE id = :id")
                .param("id", membershipId).query(Boolean.class).single()).isTrue();
    }

    // One user, one membership per room: the second Join must reuse the first, never add a row.
    @Test
    void theSameUserCannotHaveTwoMembershipsInOneRoom() {
        UUID userId = insertUser();
        UUID roomId = insertRoom(userId);
        memberships.saveAndFlush(RoomMembership.reserve(UUID.randomUUID(), roomId, userId, NOW, POLICY));

        assertThatThrownBy(() -> memberships
                .saveAndFlush(RoomMembership.reserve(UUID.randomUUID(), roomId, userId, NOW, POLICY)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }


    @Test
    void theMembershipOfAUserInARoomIsFoundByRoomAndUser() {
        UUID userId = insertUser();
        UUID roomId = insertRoom(userId);
        UUID membershipId = UUID.randomUUID();
        memberships.saveAndFlush(RoomMembership.reserve(membershipId, roomId, userId, NOW, POLICY));

        assertThat(memberships.findByRoomIdAndUserId(roomId, userId))
                .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(membershipId));
    }

    @Test
    void anotherUserInTheSameRoomHasNoMembership() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host);
        memberships.saveAndFlush(RoomMembership.reserve(UUID.randomUUID(), roomId, host, NOW, POLICY));

        assertThat(memberships.findByRoomIdAndUserId(roomId, insertUser())).isEmpty();
    }

    @Test
    void theSameUserHasNoMembershipInAnotherRoom() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host);
        memberships.saveAndFlush(RoomMembership.reserve(UUID.randomUUID(), roomId, host, NOW, POLICY));

        assertThat(memberships.findByRoomIdAndUserId(insertRoom(host), host)).isEmpty();
    }

}
