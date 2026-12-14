package com.thanh.cinetogether.watchparty.web;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.thanh.cinetogether.TestcontainersConfiguration;

// The limit per signed-in user on creating a room, joining one and asking for a media token (docs/design/api.md §1.2, RATE_LIMITED): a user
// who does these over and over is answered 429. Limits are 2 creations and 3 entries per window here; every test uses users of its own.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"app.rate-limit.rooms.create.max-requests=2", "app.rate-limit.rooms.entry.max-requests=3"})
@AutoConfigureMockMvc
class RoomsRateLimitTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private String signedInUser() {
        UUID userId = UUID.randomUUID();
        String token = "token-" + userId;
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token).header("alg", "ES256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build());
        return token;
    }

    private ResultActions join(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms/join").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"inviteCode\":\"nope\"}"));
    }

    private ResultActions mediaToken(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms/" + UUID.randomUUID() + "/media-token").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions create(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"visibility\":\"PRIVATE\"}"));
    }

    @Test
    void theFourthJoinOfAUserInAWindowIsRefusedWithHowLongToWait() throws Exception {
        String user = signedInUser();
        for (int i = 0; i < 3; i++) {
            join(user).andExpect(status().isNotFound());
        }

        String retryAfter = join(user)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andReturn().getResponse().getHeader(HttpHeaders.RETRY_AFTER);
        org.assertj.core.api.Assertions.assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
    }

    @Test
    void theThirdCreationOfAUserInAWindowIsRefused() throws Exception {
        String user = signedInUser();
        create(user).andExpect(status().isCreated());
        create(user).andExpect(status().isCreated());

        create(user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void anotherUserIsNotAffected() throws Exception {
        String busy = signedInUser();
        String other = signedInUser();
        for (int i = 0; i < 4; i++) {
            join(busy);
        }

        join(busy).andExpect(status().isTooManyRequests());
        join(other).andExpect(status().isNotFound());
    }

    @Test
    void joiningAskingForATokenAndCreatingAreCountedApart() throws Exception {
        String user = signedInUser();
        for (int i = 0; i < 4; i++) {
            join(user);
        }

        join(user).andExpect(status().isTooManyRequests());
        mediaToken(user).andExpect(status().isNotFound());
        create(user).andExpect(status().isCreated());
    }

    @Test
    void theTokenForTheMediaCallHasALimitOfItsOwn() throws Exception {
        String user = signedInUser();
        for (int i = 0; i < 3; i++) {
            mediaToken(user).andExpect(status().isNotFound());
        }

        mediaToken(user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void readingARoomIsNotLimitedHere() throws Exception {
        String user = signedInUser();
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/rooms/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer " + user))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void aRequestWithoutATokenIsStillRefusedAsUnauthenticatedAndNotCounted() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/rooms/join").contentType(MediaType.APPLICATION_JSON).content("{\"inviteCode\":\"nope\"}"))
                    .andExpect(status().isUnauthorized());
        }
    }

}
