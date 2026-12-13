package com.thanh.cinetogether.watchparty.web;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// POST /api/v1/rooms/{roomId}/media-token (docs/design/api.md §2.3 H). The rules are tested in RoomMediaTests; here the HTTP side only.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomMediaEndpointTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private RoomFixtures fixtures;

    @BeforeEach
    void fixtures() {
        fixtures = new RoomFixtures(jdbc);
    }

    private void tokenFor(String token, UUID userId) {
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token).header("alg", "ES256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build());
    }

    private ResultActions mediaToken(String token, UUID roomId) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms/" + roomId + "/media-token").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    @Test
    void aMemberGetsTheAddressAndAToken() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        tokenFor("token-a", host);

        mediaToken("token-a", roomId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("wss://media.test.invalid"))
                .andExpect(jsonPath("$.token").value(startsWith("ey")));
    }

    @Test
    void aVisitorWithoutATokenIsRefused() throws Exception {
        mockMvc.perform(post("/api/v1/rooms/" + UUID.randomUUID() + "/media-token")).andExpect(status().isUnauthorized());
    }

    @Test
    void aStrangerIsForbiddenWithTheMembershipCode() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID stranger = fixtures.user("Khách");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        tokenFor("token-s", stranger);

        mediaToken("token-s", roomId).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"));
    }

    @Test
    void anUnknownRoomIs404AndAnEndedRoomIs410() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID endedRoom = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.member(endedRoom, host, "LEFT", null);
        tokenFor("token-a", host);

        mediaToken("token-a", UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        mediaToken("token-a", endedRoom).andExpect(status().isGone()).andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

}
