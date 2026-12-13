package com.thanh.cinetogether.viewing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Set;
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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// Watching over HTTP (docs/design/api.md §2.6): who may report and read, and what comes back. The rules are in the domain tests and ViewingTests.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ViewingEndpointTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private UUID minh;
    private UUID lan;

    @BeforeEach
    void people() {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        minh = fixtures.user("Secret Minh");
        lan = fixtures.user("Secret Lan");
        tokenFor("minh-token", minh);
        tokenFor("lan-token", lan);
    }

    private void tokenFor(String token, UUID userId) {
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token).header("alg", "ES256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build());
    }

    private static String body(String movie, int seconds, int sessionSeconds) {
        return """
                {"providerKey":"kkphim","movieId":"%s","title":"Phim %s","originalTitle":"Movie %s","posterUrl":"https://img.example/%s.jpg",
                 "releaseYear":2019,"type":"SERIES","seconds":%d,"sessionSeconds":%d}
                """.formatted(movie, movie, movie, movie, seconds, sessionSeconds);
    }

    private ResultActions report(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/v1/me/viewing").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private ResultActions stats(String token) throws Exception {
        return mockMvc.perform(get("/api/v1/me/watch-stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions trending(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/trending" + query));
    }

    private static String unique() {
        return "e" + UUID.randomUUID().toString().substring(0, 8);
    }

    // ---- reporting ----

    @Test
    void aReportedBeatIsAddedToTheStatsOfTheCaller() throws Exception {
        report("minh-token", body(unique(), 10, 10)).andExpect(status().isNoContent());

        stats("minh-token")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSeconds").value(10))
                .andExpect(jsonPath("$.currentStreak").value(0))
                .andExpect(jsonPath("$.longestStreak").value(0));
        stats("lan-token").andExpect(jsonPath("$.totalSeconds").value(0));
    }

    @Test
    void aMinuteOfWatchingStartsAStreakThatTheStatsShow() throws Exception {
        String movie = unique();
        // Two beats of thirty seconds that are thirty seconds apart cannot be made in a test; the beats are sent as fast as the tolerance allows
        // (two seconds each), so a minute takes thirty of them.
        report("minh-token", body(movie, 30, 30)).andExpect(status().isNoContent());
        for (int i = 0; i < 15; i++) {
            report("minh-token", body(movie, 2, 32 + 2 * i)).andExpect(status().isNoContent());
        }

        stats("minh-token")
                .andExpect(jsonPath("$.totalSeconds").value(60))
                .andExpect(jsonPath("$.currentStreak").value(1))
                .andExpect(jsonPath("$.longestStreak").value(1))
                .andExpect(jsonPath("$.lastActiveDay").isNotEmpty());
    }

    // The user is the token's subject, never something the client sends.
    @Test
    void aUserIdInTheBodyIsIgnored() throws Exception {
        String json = body(unique(), 10, 10).replace("{", "{\"userId\":\"" + lan + "\",");

        report("minh-token", json).andExpect(status().isNoContent());

        stats("minh-token").andExpect(jsonPath("$.totalSeconds").value(10));
        stats("lan-token").andExpect(jsonPath("$.totalSeconds").value(0));
    }

    @Test
    void invalidInputIsRefusedWithAValidationError() throws Exception {
        String[] bad = {
                body("m", -1, 10),
                body("m", 10, -1),
                body("m", 100_000, 10),
                body("m", 10, 100_000),
                body("m", 10, 10).replace("https://img.example/m.jpg", "http://img.example/m.jpg"),
                body("m", 10, 10).replace("https://img.example/m.jpg", "javascript:alert(1)"),
                body("m", 10, 10).replace("\"Phim m\"", "\"  \""),
                body("m", 10, 10).replace("\"movieId\":\"m\",", ""),
                body("m", 10, 10).replace("\"seconds\":10,", ""),
                body("m", 10, 10).replace("\"releaseYear\":2019", "\"releaseYear\":1800"),
                body("m", 10, 10).replace("\"type\":\"SERIES\"", "\"type\":\"SHOW\""),
                "not json",
        };
        for (String json : bad) {
            report("minh-token", json)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        stats("minh-token").andExpect(jsonPath("$.totalSeconds").value(0));
    }

    // ---- who may call ----

    @Test
    void reportingAndTheStatsNeedAToken() throws Exception {
        mockMvc.perform(post("/api/v1/me/viewing").contentType(MediaType.APPLICATION_JSON).content(body("m", 10, 10))).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/me/watch-stats")).andExpect(status().isUnauthorized());
    }

    // ---- the most watched ----

    @Test
    void theMostWatchedNeedsNoToken() throws Exception {
        trending("").andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
    }

    @Test
    void theMostWatchedAreOrderedByThePeopleWhoSawThem() throws Exception {
        String popular = unique();
        String quiet = unique();
        report("minh-token", body(popular, 10, 30)).andExpect(status().isNoContent());
        report("lan-token", body(popular, 10, 30)).andExpect(status().isNoContent());
        report("minh-token", body(quiet, 10, 30)).andExpect(status().isNoContent());
        // Seeing it again, or before half a minute of play, does not add anybody.
        report("minh-token", body(popular, 10, 40)).andExpect(status().isNoContent());
        report("lan-token", body("never-" + popular, 10, 20)).andExpect(status().isNoContent());

        JsonNode items = JSON.readTree(trending("?limit=50").andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("items");

        List<String> order = items.valueStream().map(item -> item.path("movieId").stringValue()).filter(id -> id.equals(popular) || id.equals(quiet))
                .toList();
        assertThat(order).containsExactly(popular, quiet);
        items.valueStream().filter(item -> item.path("movieId").stringValue().equals(popular)).forEach(item -> {
            assertThat(item.path("viewers").longValue()).isEqualTo(2);
            assertThat(item.path("title").stringValue()).isEqualTo("Phim " + popular);
            assertThat(item.path("releaseYear").intValue()).isEqualTo(2019);
            assertThat(item.path("type").stringValue()).isEqualTo("SERIES");
            assertThat(item.path("posterUrl").stringValue()).isEqualTo("https://img.example/" + popular + ".jpg");
        });
        assertThat(items.valueStream().map(item -> item.path("movieId").stringValue())).doesNotContain("never-" + popular);
    }

    // Anybody may read the list, so it says nothing about who watched: only these fields come out, and no id or name of a user.
    @Test
    void theMostWatchedNeverTellsWhoWatched() throws Exception {
        report("minh-token", body(unique(), 10, 30)).andExpect(status().isNoContent());

        String raw = trending("?limit=50").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(raw).doesNotContain(minh.toString()).doesNotContain(lan.toString()).doesNotContain("Secret");
        for (JsonNode item : JSON.readTree(raw).path("items")) {
            assertThat(item.propertyNames()).isSubsetOf(Set.of("providerKey", "movieId", "title", "originalTitle", "posterUrl", "releaseYear", "type", "viewers"));
        }
    }

    @Test
    void theLimitOfTheListIsChecked() throws Exception {
        trending("?limit=1").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(org.hamcrest.Matchers.lessThanOrEqualTo(1))));
        for (String limit : new String[] { "0", "-1", "51", "abc" }) {
            trending("?limit=" + limit).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

}
