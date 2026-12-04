package com.thanh.cinetogether.watchparty.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.thanh.cinetogether.TestcontainersConfiguration;

// GET /api/v1/rooms/{roomId} (docs/design/api.md §2.3 C). The reader is the token's owner. The rules themselves are tested
// in RoomsSnapshotTests; here only the HTTP side: the body, the status codes and the error codes.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomSnapshotEndpointTests {

    private static final String INSTANT_PATTERN = "\\d{4}-\\d{2}-\\d{2}T.*Z";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    // The user exists before the request, so the profile filter keeps this display name.
    private void insertUser(UUID id, String displayName) {
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, :name, now(), now())")
                .param("id", id).param("name", displayName).update();
    }

    private UUID insertRoom(UUID hostUserId, String status) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).param("status", status).update();
        jdbc.sql("INSERT INTO room_playback_states (room_id, status, position_ms, reference_at, version) "
                + "VALUES (:id, 'PAUSED', 0, now(), 0)").param("id", roomId).update();
        return roomId;
    }

    private void insertConnectedMember(UUID roomId, UUID userId) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (gen_random_uuid(), :room, :user, 'CONNECTED', now(), now(), gen_random_uuid())")
                .param("room", roomId).param("user", userId).update();
    }

    @Test
    void aMemberGetsTheSnapshotOfTheRoom() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host, "Minh");
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        tokenFor("token-a", host);

        snapshot("token-a", roomId)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.room.id").value(roomId.toString()))
                .andExpect(jsonPath("$.room.status").value("ACTIVE"))
                .andExpect(jsonPath("$.room.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.room.hostUserId").value(host.toString()))
                .andExpect(jsonPath("$.room.inviteCode").value("code-" + roomId))
                .andExpect(jsonPath("$.room.expiresAt", matchesPattern(INSTANT_PATTERN)))
                .andExpect(jsonPath("$.room.capacity").value(6))
                .andExpect(jsonPath("$.room.occupiedSlots").value(1))
                .andExpect(jsonPath("$.room.connectedCount").value(1))
                .andExpect(jsonPath("$.members", hasSize(1)))
                .andExpect(jsonPath("$.members[0].userId").value(host.toString()))
                .andExpect(jsonPath("$.members[0].displayName").value("Minh"))
                .andExpect(jsonPath("$.members[0].status").value("CONNECTED"))
                .andExpect(jsonPath("$.me.status").value("CONNECTED"))
                .andExpect(jsonPath("$.me.reconnectDeadlineAt").doesNotExist())
                .andExpect(jsonPath("$.playback.selection").doesNotExist())
                .andExpect(jsonPath("$.playback.status").value("PAUSED"))
                .andExpect(jsonPath("$.playback.positionMs").value(0))
                .andExpect(jsonPath("$.playback.version").value(0))
                .andExpect(jsonPath("$.serverTime", matchesPattern(INSTANT_PATTERN)));
    }

    // The reader is the owner of the token: a stranger cannot read the room whatever else is in the request.
    @Test
    void aUserWhoIsNotAMemberIsForbidden() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host, "Minh");
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        tokenFor("token-a", UUID.randomUUID());

        snapshot("token-a", roomId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"));
    }

    @Test
    void anUnknownRoomIsNotFound() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        snapshot("token-a", UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
    }

    @Test
    void anEndedRoomIsGone() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host, "Minh");
        UUID roomId = insertRoom(host, "ENDED");
        tokenFor("token-a", host);

        snapshot("token-a", roomId)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    @Test
    void aRoomIdThatIsNotAUuidIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        mockMvc.perform(get("/api/v1/rooms/not-a-uuid").header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void anAnonymousRequestIsRejectedWithUnauthenticatedProblemJson() throws Exception {
        mockMvc.perform(get("/api/v1/rooms/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private ResultActions snapshot(String token, UUID roomId) throws Exception {
        return mockMvc.perform(get("/api/v1/rooms/" + roomId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void tokenFor(String token, UUID userId) {
        Jwt jwt = Jwt.withTokenValue(token)
                .header("alg", "ES256")
                .subject(userId.toString())
                .claim("email", "user@example.com")
                .claim("user_metadata", Map.of("display_name", "Linh"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        given(jwtDecoder.decode(token)).willReturn(jwt);
    }

}
