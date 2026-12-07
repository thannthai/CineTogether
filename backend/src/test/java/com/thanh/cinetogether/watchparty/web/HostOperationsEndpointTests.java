package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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

// The three Host-only endpoints (docs/design/api.md §2.3 F, G, H): end, transfer-host, kick. The rules are tested in RoomsEndTests,
// RoomsTransferHostTests and RoomsKickTests; here only the HTTP side: the body, the status codes and the error codes. The Host is
// always the token's owner.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class HostOperationsEndpointTests {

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

    private UUID insertRoom(UUID hostUserId, String status) {
        UUID roomId = UUID.randomUUID();
        jdbc.sql("INSERT INTO watch_rooms (id, invite_code, visibility, host_user_id, status, created_at, expires_at, ended_at, "
                + "end_reason) VALUES (:id, :code, 'PRIVATE', :host, :status, now() - interval '1 hour', "
                + "now() + interval '3 hours', CASE WHEN :status = 'ENDED' THEN now() END, "
                + "CASE WHEN :status = 'ENDED' THEN 'HOST_ENDED' END)")
                .param("id", roomId).param("code", "code-" + roomId).param("host", hostUserId).param("status", status).update();
        return roomId;
    }

    private UUID insertConnectedMember(UUID roomId, UUID userId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO room_memberships (id, room_id, user_id, status, joined_at, status_changed_at, connection_id) "
                + "VALUES (:id, :room, :user, 'CONNECTED', now(), now(), gen_random_uuid())")
                .param("id", id).param("room", roomId).param("user", userId).update();
        return id;
    }

    private String roomStatus(UUID roomId) {
        return jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", roomId).query(String.class).single();
    }

    private String membershipStatus(UUID membershipId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE id = :id").param("id", membershipId)
                .query(String.class).single();
    }

    // A room with a connected Host and one connected member; the token "token-host" is the Host's.
    private record Setup(UUID roomId, UUID host, UUID member, UUID memberMembership) {
    }

    private Setup roomWithHostAndMember() {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ACTIVE");
        insertConnectedMember(roomId, host);
        UUID member = insertUser();
        UUID memberMembership = insertConnectedMember(roomId, member);
        tokenFor("token-host", host);
        tokenFor("token-member", member);
        return new Setup(roomId, host, member, memberMembership);
    }

    // ---- end ----

    @Test
    void theHostEndsTheRoomAndGetsNoContent() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/end", null)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(roomStatus(room.roomId())).isEqualTo("ENDED");
    }

    @Test
    void aMemberWhoIsNotTheHostCannotEndTheRoom() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-member", "/api/v1/rooms/" + room.roomId() + "/end", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HOST_ONLY"));

        assertThat(roomStatus(room.roomId())).isEqualTo("ACTIVE");
    }

    @Test
    void aStrangerCannotEndTheRoom() throws Exception {
        Setup room = roomWithHostAndMember();
        tokenFor("token-stranger", UUID.randomUUID());

        post("token-stranger", "/api/v1/rooms/" + room.roomId() + "/end", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"));
    }

    @Test
    void endingAnUnknownRoomIsNotFound() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        post("token-a", "/api/v1/rooms/" + UUID.randomUUID() + "/end", null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
    }

    @Test
    void endingARoomThatAlreadyEndedIsGone() throws Exception {
        UUID host = insertUser();
        UUID roomId = insertRoom(host, "ENDED");
        tokenFor("token-host", host);

        post("token-host", "/api/v1/rooms/" + roomId + "/end", null)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    // ---- transfer-host ----

    @Test
    void theHostHandsTheRoomOverAndGetsTheNewHost() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/transfer-host",
                "{\"targetMembershipId\":\"" + room.memberMembership() + "\"}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.hostUserId").value(room.member().toString()));

        assertThat(jdbc.sql("SELECT host_user_id FROM watch_rooms WHERE id = :id").param("id", room.roomId())
                .query(UUID.class).single()).isEqualTo(room.member());
    }

    @Test
    void aTargetWhoCannotTakeOverIsABadRequest() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/transfer-host",
                "{\"targetMembershipId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TARGET"));
    }

    @Test
    void aMemberWhoIsNotTheHostCannotHandTheRoomOver() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-member", "/api/v1/rooms/" + room.roomId() + "/transfer-host",
                "{\"targetMembershipId\":\"" + room.memberMembership() + "\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HOST_ONLY"));
    }

    @Test
    void aMissingTargetIsAValidationError() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/transfer-host", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("'targetMembershipId' must not be null."));
    }

    @Test
    void aTargetThatIsNotAUuidIsAValidationError() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/transfer-host", "{\"targetMembershipId\":\"not-a-uuid\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ---- kick ----

    @Test
    void theHostRemovesAMemberAndGetsNoContent() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/members/" + room.memberMembership() + "/kick", null)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(membershipStatus(room.memberMembership())).isEqualTo("REMOVED");
    }

    @Test
    void theHostCannotRemoveThemself() throws Exception {
        Setup room = roomWithHostAndMember();
        UUID hostMembership = jdbc.sql("SELECT id FROM room_memberships WHERE room_id = :room AND user_id = :user")
                .param("room", room.roomId()).param("user", room.host()).query(UUID.class).single();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/members/" + hostMembership + "/kick", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TARGET"));

        assertThat(membershipStatus(hostMembership)).isEqualTo("CONNECTED");
    }

    @Test
    void aMemberWhoIsNotTheHostCannotRemoveAnyone() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-member", "/api/v1/rooms/" + room.roomId() + "/members/" + room.memberMembership() + "/kick", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HOST_ONLY"));

        assertThat(membershipStatus(room.memberMembership())).isEqualTo("CONNECTED");
    }

    @Test
    void aMembershipIdThatIsNotAUuidIsAValidationError() throws Exception {
        Setup room = roomWithHostAndMember();

        post("token-host", "/api/v1/rooms/" + room.roomId() + "/members/not-a-uuid/kick", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private ResultActions post(String token, String uri, String json) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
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
