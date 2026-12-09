package com.thanh.cinetogether.watchparty.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import com.thanh.cinetogether.TestcontainersConfiguration;
import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * What the public endpoints must never show (requirements FR-PUB-02, FR-PUB-05; api.md §2.4): a PRIVATE room, an invitation code,
 * a user id, a membership id, the name of anybody but the Host, a room that is over. The world below holds a sentinel for each of
 * these, and the tests look for them in the raw text of every answer, so a field added to a response by mistake is caught
 * whatever its name.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PublicRoomsLeakTests {

    private static final List<String> SUMMARY_KEYS = List.of("roomId", "hostDisplayName", "selection", "participantCount",
            "capacity", "available", "createdAt");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbc;

    // What exists, and what must therefore never appear.
    private UUID publicRoom;
    private UUID privateRoom;
    private UUID endedRoom;
    private UUID expiredHostRoom;
    private final List<String> secrets = new ArrayList<>();

    @BeforeEach
    void aWorldFullOfThingsThatMustStayHidden() {
        RoomFixtures fixtures = new RoomFixtures(jdbc);
        fixtures.clearRooms();

        UUID host = fixtures.user("PublicHostName");
        UUID alpha = fixtures.user("SecretMemberAlpha");
        UUID beta = fixtures.user("SecretMemberBeta");
        publicRoom = fixtures.room("PUBLIC", host).inviteCode("INVITE-SENTINEL-PUBLIC").selection("kkphim", "movie-1", "ep-1").insert();
        UUID hostMembership = fixtures.member(publicRoom, host, "CONNECTED", null);
        UUID alphaMembership = fixtures.member(publicRoom, alpha, "CONNECTED", null);
        UUID betaMembership = fixtures.member(publicRoom, beta, "DISCONNECTED", "20 seconds");

        UUID privateHost = fixtures.user("PrivateHostSecret");
        privateRoom = fixtures.room("PRIVATE", privateHost).inviteCode("INVITE-SENTINEL-PRIVATE").insert();
        fixtures.member(privateRoom, privateHost, "CONNECTED", null);

        UUID endedHost = fixtures.user("EndedHostSecret");
        endedRoom = fixtures.room("PUBLIC", endedHost).ended().inviteCode("INVITE-SENTINEL-ENDED").insert();
        fixtures.member(endedRoom, endedHost, "LEFT", null);

        UUID expiredHost = fixtures.user("ExpiredHostSecret");
        UUID visitor = fixtures.user("VisitorInExpiredHostRoom");
        expiredHostRoom = fixtures.room("PUBLIC", expiredHost).inviteCode("INVITE-SENTINEL-EXPIRED-HOST").insert();
        fixtures.member(expiredHostRoom, expiredHost, "DISCONNECTED", "-10 seconds");
        fixtures.member(expiredHostRoom, visitor, "CONNECTED", null);

        // Nothing of this may be found in any answer. (The Host's own name is allowed in hostDisplayName, and only there.)
        for (UUID id : List.of(host, alpha, beta, privateHost, endedHost, expiredHost, visitor, hostMembership, alphaMembership,
                betaMembership, privateRoom, endedRoom)) {
            secrets.add(id.toString());
        }
        secrets.addAll(List.of("INVITE-SENTINEL", "SecretMemberAlpha", "SecretMemberBeta", "PrivateHostSecret", "EndedHostSecret",
                "ExpiredHostSecret", "VisitorInExpiredHostRoom", "inviteCode", "invite_code", "userId", "user_id", "membershipId",
                "connectionId", "hostUserId", "reconnectDeadline"));
    }

    private String body(String uri) throws Exception {
        return mockMvc.perform(get(uri)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void assertNothingSecretIn(String text) {
        for (String secret : secrets) {
            assertThat(text).as("the answer must not contain '%s'", secret).doesNotContain(secret);
        }
    }

    @Test
    void thePreviewOfAPublicRoomHidesEverythingButItsSummary() throws Exception {
        assertNothingSecretIn(body("/api/v1/public-rooms/" + publicRoom));
    }

    @Test
    void theListHidesEverythingButTheSummaries() throws Exception {
        assertNothingSecretIn(body("/api/v1/public-rooms"));
    }

    // The summary is a whitelist: exactly these fields, so a new field cannot slip in unnoticed.
    @Test
    void theSummaryHasExactlyTheAllowedFields() throws Exception {
        var preview = mockMvc.perform(get("/api/v1/public-rooms/" + publicRoom)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(SUMMARY_KEYS.size()));
        var list = mockMvc.perform(get("/api/v1/public-rooms")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.items[?(@.roomId == '" + publicRoom + "')].length()").value(SUMMARY_KEYS.size()));
        for (String key : SUMMARY_KEYS) {
            preview.andExpect(jsonPath("$." + key).exists());
            list.andExpect(jsonPath("$.items[?(@.roomId == '" + publicRoom + "')]." + key).exists());
        }
    }

    @Test
    void thePublicHostNameShowsAsTheHostAndNowhereElse() throws Exception {
        String preview = body("/api/v1/public-rooms/" + publicRoom);

        assertThat(preview).contains("\"hostDisplayName\":\"PublicHostName\"");
        assertThat(preview.split("PublicHostName", -1)).hasSize(2);
    }

    @Test
    void aPrivateRoomIsNotInTheListAndAnEndedRoomEitherAndANeitherIsPreviewed() throws Exception {
        String list = body("/api/v1/public-rooms");

        assertThat(list).contains(publicRoom.toString()).contains(expiredHostRoom.toString());
        assertThat(list).doesNotContain(privateRoom.toString()).doesNotContain(endedRoom.toString());
    }

    // The private room answers exactly like a room that does not exist: nothing tells the two apart.
    @Test
    void aPrivateRoomAnswersExactlyLikeAnUnknownRoom() throws Exception {
        UUID unknown = UUID.randomUUID();
        // The answer repeats the path the client asked for (the "instance" field), so each id is replaced by a marker before the
        // two answers are compared: the id is the client's own, not something the server gave away.
        String forPrivate = mockMvc.perform(get("/api/v1/public-rooms/" + privateRoom)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString().replace(privateRoom.toString(), "{id}");
        String forUnknown = mockMvc.perform(get("/api/v1/public-rooms/" + unknown)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString().replace(unknown.toString(), "{id}");

        assertThat(forPrivate).isEqualTo(forUnknown);
        assertNothingSecretIn(forPrivate);
    }

    // The name of a Host whose reservation ran out must not show, though the room still records them as the Host.
    @Test
    void aHostWhoRanOutShowsNoName() throws Exception {
        mockMvc.perform(get("/api/v1/public-rooms/" + expiredHostRoom))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hostDisplayName").doesNotExist());
    }

    // An ended room says only that it is gone.
    @Test
    void anEndedRoomRevealsNothing() throws Exception {
        String answer = mockMvc.perform(get("/api/v1/public-rooms/" + endedRoom)).andExpect(status().isGone())
                .andReturn().getResponse().getContentAsString();

        assertThat(answer).doesNotContain("EndedHostSecret").doesNotContain("INVITE-SENTINEL");
    }

}
