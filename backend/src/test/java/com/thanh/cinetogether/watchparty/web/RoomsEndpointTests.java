package com.thanh.cinetogether.watchparty.web;

import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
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

import com.jayway.jsonpath.JsonPath;
import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.catalog.MovieSelectionCheck;
import com.thanh.cinetogether.catalog.MovieSelectionCheck.Result;
import com.thanh.cinetogether.catalog.domain.ProviderUnavailableException;

// POST /api/v1/rooms (docs/design/api.md §2.3 A): the creator is the token's owner, never something the client sends.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RoomsEndpointTests {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MovieSelectionCheck selectionCheck;

    @BeforeEach
    void everyMovieIsValidUnlessATestSaysOtherwise() {
        given(selectionCheck.check(any(), any(), any())).willReturn(Result.VALID);
    }

    @Test
    void aSignedInUserCreatesARoomAndBecomesItsHostWithAReservedSeat() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        String body = createRoom("token-a", "{\"visibility\":\"PUBLIC\"}")
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.roomId", matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.inviteCode", not(emptyString())))
                .andExpect(jsonPath("$.expiresAt", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
                .andReturn().getResponse().getContentAsString();

        String roomId = JsonPath.read(body, "$.roomId");
        assertThat(jdbc.sql("SELECT host_user_id::text FROM watch_rooms WHERE id = :id").param("id", UUID.fromString(roomId))
                .query(String.class).single()).isEqualTo(userId.toString());
        assertThat(jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :id AND user_id = :user")
                .param("id", UUID.fromString(roomId)).param("user", userId).query(String.class).single())
                .isEqualTo("DISCONNECTED");
    }

    @Test
    void theRoomIsPrivateWhenNoVisibilityIsGiven() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        createRoom("token-a", "{}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visibility").value("PRIVATE"));
    }

    @Test
    void aChosenMovieIsKeptInTheFirstPlaybackState() throws Exception {
        tokenFor("token-a", UUID.randomUUID());

        String body = createRoom("token-a",
                "{\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"movie-1\",\"episodeId\":\"tap-1\"}}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        UUID roomId = UUID.fromString(JsonPath.read(body, "$.roomId"));
        assertThat(jdbc.sql("SELECT provider_key || ',' || movie_external_id || ',' || episode_external_id "
                + "FROM room_playback_states WHERE room_id = :id").param("id", roomId).query(String.class).single())
                .isEqualTo("kkphim,movie-1,tap-1");
    }

    @Test
    void aMovieTheCatalogDoesNotKnowIsRefusedAndNoRoomIsCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);
        given(selectionCheck.check("kkphim", "missing", null)).willReturn(Result.MOVIE_NOT_FOUND);

        createRoom("token-a", "{\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"missing\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SELECTION"));

        assertThat(roomsOf(userId)).isZero();
    }

    @Test
    void aSelectionWithoutAMovieIdIsAValidationErrorAndTheCatalogIsNotAsked() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        createRoom("token-a", "{\"selection\":{\"providerKey\":\"kkphim\"}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail").value("'selection.movieId' must not be blank."));

        verify(selectionCheck, never()).check(any(), any(), any());
        assertThat(roomsOf(userId)).isZero();
    }

    @Test
    void anUnknownVisibilityIsAValidationError() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);

        createRoom("token-a", "{\"visibility\":\"SECRET\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(roomsOf(userId)).isZero();
    }

    // A client cannot name the Host: a hostUserId in the body is ignored and the token's owner is the Host.
    @Test
    void theHostIsAlwaysTheOwnerOfTheTokenWhateverTheBodySays() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);
        UUID someoneElse = UUID.randomUUID();

        String body = createRoom("token-a", "{\"hostUserId\":\"" + someoneElse + "\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        UUID roomId = UUID.fromString(JsonPath.read(body, "$.roomId"));
        assertThat(jdbc.sql("SELECT host_user_id::text FROM watch_rooms WHERE id = :id").param("id", roomId)
                .query(String.class).single()).isEqualTo(userId.toString());
    }

    @Test
    void anAnonymousRequestIsRejectedWithUnauthenticatedProblemJson() throws Exception {
        mockMvc.perform(post("/api/v1/rooms").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void aProviderFailureIsServiceUnavailableAndNoRoomIsCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        tokenFor("token-a", userId);
        given(selectionCheck.check(any(), any(), any())).willThrow(new ProviderUnavailableException("timeout"));

        createRoom("token-a", "{\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"movie-1\"}}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PROVIDER_UNAVAILABLE"));

        assertThat(roomsOf(userId)).isZero();
    }

    private int roomsOf(UUID userId) {
        return jdbc.sql("SELECT count(*) FROM watch_rooms WHERE host_user_id = :user").param("user", userId)
                .query(Integer.class).single();
    }

    private ResultActions createRoom(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/v1/rooms")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private void tokenFor(String token, UUID userId) {
        Jwt jwt = Jwt.withTokenValue(token)
                .header("alg", "ES256")
                .subject(userId.toString())
                .claim("email", "user@example.com")
                .claim("user_metadata", Map.of("display_name", "Minh"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        given(jwtDecoder.decode(token)).willReturn(jwt);
    }

}
