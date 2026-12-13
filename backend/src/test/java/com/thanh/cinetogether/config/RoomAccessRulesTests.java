package com.thanh.cinetogether.config;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.thanh.cinetogether.TestcontainersConfiguration;

/**
 * Who may call what in the Watch Party rooms API: every endpoint needs a valid token, and nothing under {@code /rooms} is public.
 * One table per question, so a change to the security rules shows up here. Membership and Host rights are not security rules of
 * this kind; the rooms themselves enforce them (see the tests of each operation).
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomAccessRulesTests {

    private static final String ROOM = "11111111-1111-4111-8111-111111111111";
    private static final String MEMBERSHIP = "22222222-2222-4222-8222-222222222222";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void tokens() {
        given(jwtDecoder.decode("good")).willReturn(Jwt.withTokenValue("good")
                .header("alg", "ES256")
                .subject(UUID.randomUUID().toString())
                .claim("email", "user@example.com")
                .claim("user_metadata", Map.of("display_name", "Linh"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());
        given(jwtDecoder.decode("bad")).willThrow(new BadJwtException("not a valid token"));
    }

    // 401 means the request was stopped by security, before any room logic ran. The same body whatever the reason (api.md §1.2).
    @ParameterizedTest(name = "{0} {1} without a token is 401")
    @CsvSource({
            "POST,   /api/v1/rooms",
            "POST,   /api/v1/rooms/join",
            "GET,    /api/v1/rooms/" + ROOM,
            "GET,    /api/v1/rooms/" + ROOM + "/messages",
            "POST,   /api/v1/rooms/" + ROOM + "/messages",
            "POST,   /api/v1/rooms/" + ROOM + "/media-token",
            "POST,   /api/v1/rooms/" + ROOM + "/leave",
            "POST,   /api/v1/rooms/" + ROOM + "/transfer-host",
            "POST,   /api/v1/rooms/" + ROOM + "/members/" + MEMBERSHIP + "/kick",
            "POST,   /api/v1/rooms/" + ROOM + "/end",
            "DELETE, /api/v1/rooms/" + ROOM,
            "GET,    /api/v1/rooms"
    })
    void anonymousAccessIsRefused(String method, String uri) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), uri))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @ParameterizedTest(name = "{0} {1} with an invalid token is 401")
    @CsvSource({
            "POST,   /api/v1/rooms/join",
            "GET,    /api/v1/rooms/" + ROOM,
            "GET,    /api/v1/rooms/" + ROOM + "/messages",
            "POST,   /api/v1/rooms/" + ROOM + "/leave",
            "POST,   /api/v1/rooms/" + ROOM + "/media-token",
            "POST,   /api/v1/rooms/" + ROOM + "/end"
    })
    void anInvalidTokenIsRefused(String method, String uri) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), uri).header(HttpHeaders.AUTHORIZATION, "Bearer bad"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    // With a valid token the request gets past security and reaches the rooms: a room that does not exist is 404 (or 400 for a
    // body that breaks the rules), never 401 or 403 from security.
    @ParameterizedTest(name = "{0} {1} with a valid token is {3}")
    @CsvSource(delimiter = '|', value = {
            "POST|/api/v1/rooms/join|{\"inviteCode\":\"nope\"}|404",
            "POST|/api/v1/rooms/join|{}|400",
            "GET|/api/v1/rooms/" + ROOM + "||404",
            "GET|/api/v1/rooms/" + ROOM + "/messages||404",
            "POST|/api/v1/rooms/" + ROOM + "/leave||404",
            "POST|/api/v1/rooms/" + ROOM + "/media-token||404",
            "POST|/api/v1/rooms/" + ROOM + "/transfer-host|{\"targetMembershipId\":\"" + MEMBERSHIP + "\"}|404",
            "POST|/api/v1/rooms/" + ROOM + "/members/" + MEMBERSHIP + "/kick||404",
            "POST|/api/v1/rooms/" + ROOM + "/end||404"
    })
    void aValidTokenReachesTheRooms(String method, String uri, String body, int expectedStatus) throws Exception {
        var request = request(HttpMethod.valueOf(method), uri).header(HttpHeaders.AUTHORIZATION, "Bearer good");
        if (body != null && !body.isBlank()) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }

        mockMvc.perform(request).andExpect(status().is(expectedStatus));
    }

    // The public rooms are the one part of the rooms API open without a token, and only for reading: 200 and 404 mean the request got
    // past security (a room that does not exist is 404), 401 means it was stopped there. Anything else under the path stays closed.
    @ParameterizedTest(name = "{0} {1} without a token is {2}")
    @CsvSource({
            "GET,    /api/v1/public-rooms,                          200",
            "GET,    /api/v1/public-rooms/" + ROOM + ",             404",
            "POST,   /api/v1/public-rooms,                          401",
            "POST,   /api/v1/public-rooms/" + ROOM + ",             401",
            "DELETE, /api/v1/public-rooms/" + ROOM + ",             401",
            "GET,    /api/v1/public-rooms/" + ROOM + "/anything,    401"
    })
    void thePublicRoomsAreOpenOnlyForReading(String method, String uri, int expectedStatus) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), uri)).andExpect(status().is(expectedStatus));
    }

    // The browser asks first (preflight) before a POST with a token; the frontend origin must be allowed to.
    @Test
    void preflightForTheRoomsIsAllowedFromTheFrontendOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/rooms/join")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

}
