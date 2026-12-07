package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

// POST /api/v1/rooms/join with a "roomId" (docs/design/api.md §2.3 B): a PUBLIC room by its id. Exactly one of "inviteCode" and
// "roomId" is given. The rules of joining are tested in RoomsJoinPublicTests; here only the HTTP side.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class JoinPublicRoomEndpointTests {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private UUID insertRoom(String visibility, String status) {
        UUID host = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'Host', now(), now())")
                .param("id", host).update();
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, :visibility, :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("visibility", visibility).param("host", host)
                .param("status", status).update();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (gen_random_uuid(), :room, :user, 'CONNECTED', now(), now(), gen_random_uuid())")
                .param("room", roomId).param("user", host).update();
        return roomId;
    }

    private String membershipStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).optional().orElse(null);
    }

    @Test
    void aSignedInUserJoinsAPublicRoomByItsId() throws Exception {
        UUID roomId = insertRoom("PUBLIC", "ACTIVE");
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        join("token-a", "{\"roomId\":\"" + roomId + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.membershipId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.status").value("DISCONNECTED"))
                .andExpect(jsonPath("$.reconnectDeadlineAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")));

        assertThat(membershipStatus(roomId, userId)).isEqualTo("DISCONNECTED");
    }

    // The answer for a PRIVATE room must be the same, byte for byte in the parts a client sees, as for a room that does not exist.
    @Test
    void aPrivateRoomAnswersExactlyLikeAnUnknownRoom() throws Exception {
        UUID privateRoom = insertRoom("PRIVATE", "ACTIVE");
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        String forPrivate = join("token-a", "{\"roomId\":\"" + privateRoom + "\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"))
                .andReturn().getResponse().getContentAsString();
        String forUnknown = join("token-a", "{\"roomId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(forPrivate).isEqualTo(forUnknown);
        assertThat(membershipStatus(privateRoom, userId)).isNull();
    }

    @Test
    void anEndedPublicRoomIsGone() throws Exception {
        UUID roomId = insertRoom("PUBLIC", "ENDED");
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"roomId\":\"" + roomId + "\"}")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    @Test
    void givingBothAnInvitationCodeAndARoomIdIsAValidationError() throws Exception {
        UUID roomId = insertRoom("PUBLIC", "ACTIVE");
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"inviteCode\":\"code-" + roomId + "\",\"roomId\":\"" + roomId + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void aRoomIdThatIsNotAUuidIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"roomId\":\"not-a-uuid\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void aBlankInvitationCodeWithoutARoomIdIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"inviteCode\":\"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private ResultActions join(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms/join")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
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
