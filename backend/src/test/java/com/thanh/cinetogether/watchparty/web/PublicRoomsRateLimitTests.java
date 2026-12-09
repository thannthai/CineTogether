package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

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

// The limit on the public rooms (docs/design/api.md §2.4): too many requests from one client are answered 429 RATE_LIMITED. The limit is
// set to 3 here; each test is a client of its own (an address of its own), so the counts of one test do not touch another's.
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.rate-limit.public-rooms.max-requests=3")
@AutoConfigureMockMvc
class PublicRoomsRateLimitTests {

    private static final AtomicInteger NEXT_CLIENT = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private String newClient() {
        return "10.20.30." + NEXT_CLIENT.getAndIncrement();
    }

    private ResultActions listFrom(String client) throws Exception {
        return mockMvc.perform(get("/api/v1/public-rooms").with(request -> {
            request.setRemoteAddr(client);
            return request;
        }));
    }

    private ResultActions previewFrom(String client, UUID roomId) throws Exception {
        return mockMvc.perform(get("/api/v1/public-rooms/" + roomId).with(request -> {
            request.setRemoteAddr(client);
            return request;
        }));
    }

    @Test
    void theFourthRequestInAWindowIsRefused() throws Exception {
        String client = newClient();
        listFrom(client).andExpect(status().isOk());
        listFrom(client).andExpect(status().isOk());
        listFrom(client).andExpect(status().isOk());

        String retryAfter = listFrom(client)
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andReturn().getResponse().getHeader(HttpHeaders.RETRY_AFTER);

        assertThat(Long.parseLong(retryAfter)).isBetween(1L, 60L);
    }

    // The list and the preview count together: one client, one limit for the public rooms.
    @Test
    void theListAndThePreviewShareTheLimit() throws Exception {
        String client = newClient();
        listFrom(client).andExpect(status().isOk());
        previewFrom(client, UUID.randomUUID()).andExpect(status().isNotFound());
        listFrom(client).andExpect(status().isOk());

        previewFrom(client, UUID.randomUUID()).andExpect(status().isTooManyRequests());
    }

    @Test
    void eachClientHasItsOwnLimit() throws Exception {
        String busy = newClient();
        for (int i = 0; i < 4; i++) {
            listFrom(busy);
        }
        listFrom(busy).andExpect(status().isTooManyRequests());

        listFrom(newClient()).andExpect(status().isOk());
    }

    // Only the public rooms are limited: a protected endpoint, called with a valid token so that it really reaches its controller, is
    // called much more often than the limit and still answers its own way (404 for a room that does not exist), never 429. (Without a
    // token it would be stopped by security first and prove nothing.)
    @Test
    void otherEndpointsAreNotLimited() throws Exception {
        String client = newClient();
        UUID userId = UUID.randomUUID();
        given(jwtDecoder.decode("token-a")).willReturn(Jwt.withTokenValue("token-a")
                .header("alg", "ES256")
                .subject(userId.toString())
                .claim("email", "user@example.com")
                .claim("user_metadata", Map.of("display_name", "Linh"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build());

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get("/api/v1/rooms/" + UUID.randomUUID())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer token-a")
                            .with(request -> {
                                request.setRemoteAddr(client);
                                return request;
                            }))
                    .andExpect(status().isNotFound());
        }
    }

    // A refused request is not given away for nothing: the 429 itself carries nothing about the rooms.
    @Test
    void theRefusalDoesNotTellAnythingAboutTheRooms() throws Exception {
        String client = newClient();
        for (int i = 0; i < 3; i++) {
            listFrom(client);
        }

        String body = listFrom(client).andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("items").doesNotContain("roomId");
    }

}
