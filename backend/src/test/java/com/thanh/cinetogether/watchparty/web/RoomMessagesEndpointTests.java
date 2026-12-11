package com.thanh.cinetogether.watchparty.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// GET /api/v1/rooms/{roomId}/messages (docs/design/api.md §2.3 D). The rules are tested in RoomChatRecentTests; here the HTTP side only.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomMessagesEndpointTests {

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

    private ResultActions messages(String token, UUID roomId, String query) throws Exception {
        return mockMvc.perform(get("/api/v1/rooms/" + roomId + "/messages" + query).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void said(UUID roomId, UUID sender, String text, String ago) {
        jdbc.sql("INSERT INTO room_chat_messages (room_id, sender_user_id, content, created_at) VALUES (:room, :sender, :text, now() - CAST(:ago AS interval))")
                .param("room", roomId).param("sender", sender).param("text", text).param("ago", ago).update();
    }

    @Test
    void aMemberGetsTheRecentMessagesOldestFirst() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        said(roomId, host, "second", "1 minute");
        said(roomId, host, "first", "2 minutes");
        tokenFor("token-a", host);

        messages("token-a", roomId, "")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].content").value("first"))
                .andExpect(jsonPath("$.items[1].content").value("second"))
                .andExpect(jsonPath("$.items[0].id").isNumber())
                .andExpect(jsonPath("$.items[0].senderUserId").value(host.toString()))
                .andExpect(jsonPath("$.items[0].senderDisplayName").value("Minh"))
                .andExpect(jsonPath("$.items[0].createdAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")));
    }

    @Test
    void theLimitParameterIsHonoured() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        said(roomId, host, "old", "3 minutes");
        said(roomId, host, "mid", "2 minutes");
        said(roomId, host, "new", "1 minute");
        tokenFor("token-a", host);

        messages("token-a", roomId, "?limit=2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].content").value("mid"));
    }

    @Test
    void aLimitOutOfRangeOrNotANumberIs400() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        tokenFor("token-a", host);

        for (String limit : new String[] {"0", "51", "-3", "abc"}) {
            messages("token-a", roomId, "?limit=" + limit)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void whoHoldsNoSeatIs403() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        UUID stranger = fixtures.user("Ana");
        tokenFor("token-b", stranger);

        messages("token-b", roomId, "")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_REQUIRED"));
    }

    @Test
    void anUnknownRoomIs404AndAnEndedRoomIs410() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID ended = fixtures.room("PRIVATE", host).ended().insert();
        fixtures.connectedMember(ended, host, UUID.randomUUID());
        tokenFor("token-a", host);

        messages("token-a", UUID.randomUUID(), "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
        messages("token-a", ended, "").andExpect(status().isGone()).andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

}
