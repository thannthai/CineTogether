package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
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
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;

// POST /api/v1/rooms/join (docs/design/api.md §2.3 B), by invitation code. The user is the token's owner, never something the
// client sends. Rooms and members are inserted with SQL; the joining user is created by the profile filter from the token.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class JoinRoomEndpointTests {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private record TestRoom(UUID id, String inviteCode) {
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO app_users (id, display_name, created_at, updated_at) VALUES (:id, 'User', now(), now())")
                .param("id", id).update();
        return id;
    }

    private TestRoom insertRoom(String status, String expiresIn) {
        UUID host = insertUser();
        UUID roomId = UUID.randomUUID();
        String code = InviteCodes.secure().next();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '5 hours', "
                + "now() + CAST(:expires AS interval), CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", code).param("host", host).param("status", status)
                .param("expires", expiresIn).update();
        insertConnectedMember(roomId, host);
        return new TestRoom(roomId, code);
    }

    private void insertConnectedMember(UUID roomId, UUID userId) {
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (gen_random_uuid(), :room, :user, 'CONNECTED', now(), now(), gen_random_uuid())")
                .param("room", roomId).param("user", userId).update();
    }

    private String membershipStatus(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", roomId).param("user", userId).query(String.class).optional().orElse(null);
    }

    @Test
    void aSignedInUserJoinsByInvitationCodeAndGetsAReservedSeat() throws Exception {
        TestRoom room = insertRoom("ACTIVE", "3 hours");
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        join("token-a", "{\"inviteCode\":\"" + room.inviteCode() + "\"}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.roomId").value(room.id().toString()))
                .andExpect(jsonPath("$.membershipId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.status").value("DISCONNECTED"))
                .andExpect(jsonPath("$.reconnectDeadlineAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")));

        assertThat(membershipStatus(room.id(), userId)).isEqualTo("DISCONNECTED");
    }

    // A userId in the body is ignored: the seat is reserved for the owner of the token.
    @Test
    void theSeatIsAlwaysForTheOwnerOfTheTokenWhateverTheBodySays() throws Exception {
        TestRoom room = insertRoom("ACTIVE", "3 hours");
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);
        UUID someoneElse = insertUser();

        join("token-a", "{\"inviteCode\":\"" + room.inviteCode() + "\",\"userId\":\"" + someoneElse + "\"}")
                .andExpect(status().isOk());

        assertThat(membershipStatus(room.id(), userId)).isEqualTo("DISCONNECTED");
        assertThat(membershipStatus(room.id(), someoneElse)).isNull();
    }

    @Test
    void aMemberAlreadySeatedGetsTheirMembershipBack() throws Exception {
        TestRoom room = insertRoom("ACTIVE", "3 hours");
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);
        String body = "{\"inviteCode\":\"" + room.inviteCode() + "\"}";
        join("token-a", body).andExpect(status().isOk());

        join("token-a", body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCONNECTED"));
    }

    @Test
    void anUnknownInvitationCodeIsNotFound() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"inviteCode\":\"no-such-code\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVALID_INVITE"));
    }

    @Test
    void aFullRoomIsAConflictAndNoSeatIsReserved() throws Exception {
        TestRoom room = insertRoom("ACTIVE", "3 hours");
        for (int i = 0; i < 5; i++) {
            insertConnectedMember(room.id(), insertUser());
        }
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        join("token-a", "{\"inviteCode\":\"" + room.inviteCode() + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROOM_FULL"));

        assertThat(membershipStatus(room.id(), userId)).isNull();
    }

    @Test
    void anEndedRoomIsGone() throws Exception {
        TestRoom room = insertRoom("ENDED", "3 hours");
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"inviteCode\":\"" + room.inviteCode() + "\"}")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    // The room is past its lifetime though nobody has ended it: Join ends it, answers 410, and the ending is kept.
    @Test
    void aRoomPastItsLifetimeIsGoneAndIsNowEnded() throws Exception {
        TestRoom room = insertRoom("ACTIVE", "-1 hour");
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{\"inviteCode\":\"" + room.inviteCode() + "\"}")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));

        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", room.id())
                .query(String.class).single()).isEqualTo("ENDED");
    }

    @Test
    void aMissingOrBlankInvitationCodeIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("'joinTarget' must be exactly one of inviteCode and roomId."));
        join("token-a", "{\"inviteCode\":\"   \"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void aBodyThatIsNotJsonIsAValidationError() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        join("token-a", "{not json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void anAnonymousRequestIsRejectedWithUnauthenticatedProblemJson() throws Exception {
        mockMvc.perform(post("/api/v1/rooms/join").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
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
