package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

// POST /api/v1/rooms/{roomId}/leave (docs/design/api.md §2.3 E): no body, and the one who leaves is the token's owner. The three
// Host cases are tested in RoomsLeaveTests; here only the HTTP side: the body, the status codes and the error codes.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LeaveRoomEndpointTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private void insertUser(UUID id) {
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
    }

    private UUID insertRoom(UUID hostUserId, String status) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).param("status", status).update();
        return roomId;
    }

    private void insertConnectedMember(UUID roomId, UUID userId) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (gen_random_uuid(), :room, :user, 'CONNECTED', now(), now(), gen_random_uuid())")
                .param("room", roomId).param("user", userId).update();
    }

    private String membershipStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).single();
    }

    @Test
    void anOrdinaryMemberLeavesAndGetsLeft() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host);
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        UUID member = UUID.randomUUID();
        insertUser(member);
        insertConnectedMember(roomId, member);
        tokenFor("token-a", member);

        leave("token-a", roomId)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.outcome").value("LEFT"))
                .andExpect(jsonPath("$.newHostUserId").doesNotExist());

        assertThat(membershipStatus(roomId, member)).isEqualTo("LEFT");
    }

    @Test
    void theHostLeavingNamesTheNewHost() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host);
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        UUID successor = UUID.randomUUID();
        insertUser(successor);
        insertConnectedMember(roomId, successor);
        tokenFor("token-a", host);

        leave("token-a", roomId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("HOST_TRANSFERRED"))
                .andExpect(jsonPath("$.newHostUserId").value(successor.toString()));
    }

    // The last one out ends the room: that is a success (200 ROOM_ENDED) for the one who leaves, not an error.
    @Test
    void theHostLeavingAnEmptyRoomEndsIt() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host);
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        tokenFor("token-a", host);

        leave("token-a", roomId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ROOM_ENDED"))
                .andExpect(jsonPath("$.newHostUserId").doesNotExist());

        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single())
                .isEqualTo("ENDED");
    }

    @Test
    void aUserWhoIsNotAMemberIsForbidden() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host);
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        tokenFor("token-a", UUID.randomUUID());

        leave("token-a", roomId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"));
    }

    @Test
    void anUnknownRoomIsNotFound() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        leave("token-a", UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
    }

    @Test
    void anEndedRoomIsGone() throws Exception {
        UUID host = UUID.randomUUID();
        insertUser(host);
        UUID roomId = insertRoom(host, "ENDED");
        tokenFor("token-a", host);

        leave("token-a", roomId)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    @Test
    void aRoomIdThatIsNotAUuidIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        mockMvc.perform(post("/api/v1/rooms/not-a-uuid/leave").header(HttpHeaders.AUTHORIZATION, "Bearer token-a"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void anAnonymousRequestIsRejectedWithUnauthenticatedProblemJson() throws Exception {
        mockMvc.perform(post("/api/v1/rooms/" + UUID.randomUUID() + "/leave"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private ResultActions leave(String token, UUID roomId) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms/" + roomId + "/leave").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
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
