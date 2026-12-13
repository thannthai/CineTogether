package com.thanh.cinetogether.watchprogress.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

// Continue watching over HTTP (docs/design/api.md §2.5): who may read and write, and what comes back. The rules are in ProgressRulesTests.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class WatchProgressEndpointTests {

    private static final String BASE = "/api/v1/me/watch-progress";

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
        minh = fixtures.user("Minh");
        lan = fixtures.user("Lan");
        tokenFor("minh-token", minh);
        tokenFor("lan-token", lan);
    }

    private void tokenFor(String token, UUID userId) {
        given(jwtDecoder.decode(token)).willReturn(Jwt.withTokenValue(token).header("alg", "ES256").subject(userId.toString())
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build());
    }

    private static String body(String movie, String episode, long positionMs, long durationMs) {
        return """
                {"providerKey":"kkphim","movieId":"%s","episodeId":"%s","positionMs":%d,"durationMs":%d,
                 "title":"Phim %s","originalTitle":"Movie %s","posterUrl":"https://img.example/%s.jpg","episodeTitle":"Tập %s"}
                """.formatted(movie, episode, positionMs, durationMs, movie, movie, movie, episode);
    }

    private ResultActions save(String token, String json) throws Exception {
        return mockMvc.perform(put(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions list(String token, String query) throws Exception {
        return mockMvc.perform(get(BASE + query).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private int rowsOf(UUID user) {
        return jdbc.sql("SELECT count(*) FROM watch_progress WHERE user_id = :u").param("u", user).query(Integer.class).single();
    }

    // ---- saving ----

    @Test
    void aSavedPositionIsListedAndCanBeReadBack() throws Exception {
        save("minh-token", body("ao-ashi", "2", 180_000, 1_500_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("SAVED"));

        list("minh-token", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].providerKey").value("kkphim"))
                .andExpect(jsonPath("$.items[0].movieId").value("ao-ashi"))
                .andExpect(jsonPath("$.items[0].episodeId").value("2"))
                .andExpect(jsonPath("$.items[0].episodeTitle").value("Tập 2"))
                .andExpect(jsonPath("$.items[0].positionMs").value(180_000))
                .andExpect(jsonPath("$.items[0].durationMs").value(1_500_000))
                .andExpect(jsonPath("$.items[0].title").value("Phim ao-ashi"))
                .andExpect(jsonPath("$.items[0].originalTitle").value("Movie ao-ashi"))
                .andExpect(jsonPath("$.items[0].posterUrl").value("https://img.example/ao-ashi.jpg"))
                .andExpect(jsonPath("$.items[0].updatedAt").isNotEmpty());
        mockMvc.perform(get(BASE + "/kkphim/ao-ashi").header(HttpHeaders.AUTHORIZATION, "Bearer minh-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.episodeId").value("2"))
                .andExpect(jsonPath("$.positionMs").value(180_000));
    }

    @Test
    void watchingAnotherEpisodeOfTheSameMovieReplacesTheEntry() throws Exception {
        save("minh-token", body("ao-ashi", "2", 180_000, 1_500_000)).andExpect(status().isOk());
        save("minh-token", body("ao-ashi", "3", 600_000, 1_500_000)).andExpect(status().isOk());

        list("minh-token", "").andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].episodeId").value("3"));
    }

    @Test
    void theFirstSecondsAreNotSavedAndWhatWasSavedStays() throws Exception {
        save("minh-token", body("ao-ashi", "2", 180_000, 1_500_000)).andExpect(status().isOk());

        save("minh-token", body("ao-ashi", "2", 5_000, 1_500_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        list("minh-token", "").andExpect(jsonPath("$.items[0].positionMs").value(180_000));
    }

    @Test
    void aMovieWatchedToItsEndLeavesTheList() throws Exception {
        save("minh-token", body("ao-ashi", "2", 180_000, 1_500_000)).andExpect(status().isOk());

        save("minh-token", body("ao-ashi", "2", 1_450_000, 1_500_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("FINISHED"));

        list("minh-token", "").andExpect(jsonPath("$.items", hasSize(0)));
        assertThat(rowsOf(minh)).isZero();
    }

    // The user is the token's subject, never something the client sends.
    @Test
    void aUserIdInTheBodyIsIgnored() throws Exception {
        String json = body("ao-ashi", "2", 180_000, 1_500_000).replace("{", "{\"userId\":\"" + lan + "\",");

        save("minh-token", json).andExpect(status().isOk());

        assertThat(rowsOf(minh)).isEqualTo(1);
        assertThat(rowsOf(lan)).isZero();
    }

    // ---- refusing what makes no sense ----

    @Test
    void invalidInputIsRefusedWithAValidationError() throws Exception {
        String[] bad = {
                body("m", "e", -1, 1_500_000),
                body("m", "e", 1_600_000, 1_500_000),
                body("m", "e", 100_000, 0),
                body("m", "e", 100_000, 1_500_000).replace("https://img.example/m.jpg", "http://img.example/m.jpg"),
                body("m", "e", 100_000, 1_500_000).replace("https://img.example/m.jpg", "javascript:alert(1)"),
                body("m", "e", 100_000, 1_500_000).replace("\"Phim m\"", "\"  \""),
                body("m", "e", 100_000, 1_500_000).replace("\"movieId\":\"m\",", ""),
                body("m", "e", 100_000, 1_500_000).replace("\"positionMs\":100000,", ""),
                "not json",
        };
        for (String json : bad) {
            save("minh-token", json)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        assertThat(rowsOf(minh)).isZero();
    }

    // ---- reading ----

    @Test
    void whenNothingWasSavedTheListIsEmptyAndTheMovieIsNotFound() throws Exception {
        list("minh-token", "").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));

        mockMvc.perform(get(BASE + "/kkphim/never-watched").header(HttpHeaders.AUTHORIZATION, "Bearer minh-token"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PROGRESS_NOT_FOUND"));
    }

    @Test
    void theListIsNewestFirstAndTheLimitIsChecked() throws Exception {
        save("minh-token", body("a", "1", 180_000, 1_500_000)).andExpect(status().isOk());
        Thread.sleep(20);
        save("minh-token", body("b", "1", 180_000, 1_500_000)).andExpect(status().isOk());

        list("minh-token", "").andExpect(jsonPath("$.items[0].movieId").value("b")).andExpect(jsonPath("$.items[1].movieId").value("a"));
        list("minh-token", "?limit=1").andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].movieId").value("b"));
        for (String limit : new String[] { "0", "-1", "51", "abc" }) {
            list("minh-token", "?limit=" + limit).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // What one user watched is private: another user sees nothing of it, and cannot remove it.
    @Test
    void whatOneUserWatchedIsInvisibleToAnother() throws Exception {
        save("minh-token", body("secret", "1", 180_000, 1_500_000)).andExpect(status().isOk());

        list("lan-token", "").andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get(BASE + "/kkphim/secret").header(HttpHeaders.AUTHORIZATION, "Bearer lan-token")).andExpect(status().isNotFound());
        mockMvc.perform(delete(BASE + "/kkphim/secret").header(HttpHeaders.AUTHORIZATION, "Bearer lan-token")).andExpect(status().isNoContent());
        assertThat(rowsOf(minh)).isEqualTo(1);
    }

    // ---- removing ----

    @Test
    void anEntryCanBeRemovedAndRemovingTwiceIsFine() throws Exception {
        save("minh-token", body("ao-ashi", "2", 180_000, 1_500_000)).andExpect(status().isOk());

        mockMvc.perform(delete(BASE + "/kkphim/ao-ashi").header(HttpHeaders.AUTHORIZATION, "Bearer minh-token")).andExpect(status().isNoContent());
        mockMvc.perform(delete(BASE + "/kkphim/ao-ashi").header(HttpHeaders.AUTHORIZATION, "Bearer minh-token")).andExpect(status().isNoContent());

        assertThat(rowsOf(minh)).isZero();
    }

    // ---- who may call ----

    @Test
    void everyCallNeedsAToken() throws Exception {
        mockMvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(body("a", "1", 180_000, 1_500_000))).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(BASE + "/kkphim/a")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(BASE + "/kkphim/a")).andExpect(status().isUnauthorized());
    }

}
