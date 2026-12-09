package com.thanh.cinetogether.watchparty.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

// GET /api/v1/public-rooms and /api/v1/public-rooms/{roomId} (docs/design/api.md §2.4): no token, read only. The rules are tested in
// PublicRoomsTests; here only the HTTP side: the body, the status codes and the error codes. No token is sent in any of these.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PublicRoomsEndpointTests {

    private static final String INSTANT_PATTERN = "\\d{4}-\\d{2}-\\d{2}T.*Z";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    private RoomFixtures fixtures;

    @BeforeEach
    void freshRooms() {
        fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();
    }

    @Test
    void aVisitorWithoutAnAccountSeesThePreviewOfAPublicRoom() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", "ep-2").insert();
        fixtures.member(roomId, host, "CONNECTED", null);
        fixtures.member(roomId, fixtures.user("Lan"), "CONNECTED", null);

        mockMvc.perform(get("/api/v1/public-rooms/" + roomId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.hostDisplayName").value("Minh"))
                .andExpect(jsonPath("$.selection.providerKey").value("kkphim"))
                .andExpect(jsonPath("$.selection.movieId").value("movie-1"))
                .andExpect(jsonPath("$.selection.episodeId").value("ep-2"))
                .andExpect(jsonPath("$.participantCount").value(2))
                .andExpect(jsonPath("$.capacity").value(6))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.matchesPattern(INSTANT_PATTERN)));
    }

    @Test
    void aVisitorSeesTheListInThePaginationEnvelope() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).insert();
        fixtures.member(roomId, host, "CONNECTED", null);

        mockMvc.perform(get("/api/v1/public-rooms"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void thePageAndSizeAreRead() throws Exception {
        UUID host = fixtures.user("Minh");
        for (int i = 0; i < 3; i++) {
            UUID roomId = fixtures.room("PUBLIC", host).createdAgo((i + 1) + " minutes").insert();
            fixtures.member(roomId, host, "CONNECTED", null);
        }

        mockMvc.perform(get("/api/v1/public-rooms?page=1&size=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"size=51", "size=0", "page=-1", "size=abc", "page=x"})
    void aPageOrSizeOutOfRangeIsAValidationError(String query) throws Exception {
        mockMvc.perform(get("/api/v1/public-rooms?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void aPrivateRoomIsNotFound() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PRIVATE", host).insert();

        mockMvc.perform(get("/api/v1/public-rooms/" + roomId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
    }

    @Test
    void anUnknownRoomIsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/public-rooms/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"));
    }

    @Test
    void anEndedRoomIsGone() throws Exception {
        UUID host = fixtures.user("Minh");
        UUID roomId = fixtures.room("PUBLIC", host).ended().insert();

        mockMvc.perform(get("/api/v1/public-rooms/" + roomId))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("ROOM_ENDED"));
    }

    @Test
    void aRoomIdThatIsNotAUuidIsAValidationError() throws Exception {
        mockMvc.perform(get("/api/v1/public-rooms/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

}
