package com.thanh.cinetogether.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * Many people press "join" for the same last seat at the same moment, through the real HTTP stack and a real server with a small database
 * pool (docs/development/watch-party-plan.md 6.2a). The seat must go to exactly as many people as there are free seats, the others must be
 * told the room is full, and nothing may fail with a server error or leave the server worse afterwards.
 */
@Tag("load")
class JoinContentionLoadTest {

    private static LoadEnvironment environment;
    private static LoadApi api;
    private static JdbcClient jdbc;
    private static RoomFixtures fixtures;

    @BeforeAll
    static void start() {
        environment = LoadEnvironment.shared();
        api = new LoadApi(environment);
        jdbc = environment.jdbc();
        fixtures = new RoomFixtures(jdbc);
    }

    // A PUBLIC room with a connected Host and some more connected members; the room holds six.
    private record Room(UUID id, UUID host) {
    }

    private Room roomWithSeatsTaken(int taken) {
        UUID host = fixtures.user("Host");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", null).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        for (int i = 1; i < taken; i++) {
            fixtures.connectedMember(roomId, fixtures.user("Member " + i), UUID.randomUUID());
        }
        return new Room(roomId, host);
    }

    private List<UUID> users(int count) {
        List<UUID> users = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            users.add(fixtures.user("Contender " + i));
        }
        return users;
    }

    private List<LoadApi.Response> everyoneJoins(Room room, List<UUID> contenders) throws Exception {
        List<Callable<LoadApi.Response>> tasks = contenders.stream()
                .<Callable<LoadApi.Response>>map(user -> () -> api.call("POST", "/api/v1/rooms/join", user, "{\"roomId\":\"" + room.id() + "\"}"))
                .toList();
        return LoadApi.race(tasks);
    }

    private static Map<Integer, Long> byStatus(List<LoadApi.Response> responses) {
        return responses.stream().collect(Collectors.groupingBy(LoadApi.Response::status, TreeMap::new, Collectors.counting()));
    }

    private static String slowest(List<LoadApi.Response> responses) {
        return String.format("slowest answer %.0f ms", responses.stream().mapToLong(LoadApi.Response::nanos).max().orElse(0) / 1e6);
    }

    private int occupiedSeats(UUID roomId) {
        return jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND (status = 'CONNECTED' "
                + "OR (status = 'DISCONNECTED' AND reconnect_deadline_at > now()))").param("room", roomId).query(Integer.class).single();
    }

    private void theServerIsStillWell() {
        assertThat(environment.serverAlive()).isTrue();
        assertThat(environment.healthStatus()).isEqualTo(200);
    }

    @Test
    void fiftyPeopleForTheLastSeatOneGetsIt() throws Exception {
        Room room = roomWithSeatsTaken(5);
        List<UUID> contenders = users(50);
        long since = System.currentTimeMillis();

        List<LoadApi.Response> responses = everyoneJoins(room, contenders);

        Stats.report("50 people for the last seat", "statuses " + byStatus(responses), slowest(responses),
                Stats.serverSummary(environment.samplesSince(since)));
        assertThat(byStatus(responses)).containsEntry(200, 1L).containsEntry(409, 49L).hasSize(2);
        assertThat(occupiedSeats(room.id())).isEqualTo(6);
        theServerIsStillWell();
    }

    @Test
    void fiftyPeopleForThreeSeatsThreeGetThem() throws Exception {
        Room room = roomWithSeatsTaken(3);

        List<LoadApi.Response> responses = everyoneJoins(room, users(50));

        Stats.report("50 people for 3 free seats", "statuses " + byStatus(responses), slowest(responses));
        assertThat(byStatus(responses)).containsEntry(200, 3L).containsEntry(409, 47L).hasSize(2);
        assertThat(occupiedSeats(room.id())).isEqualTo(6);
        theServerIsStillWell();
    }

    @Test
    void oneUserPressingJoinThirtyTimesAtOnceTakesOneSeat() throws Exception {
        Room room = roomWithSeatsTaken(2);
        UUID eager = fixtures.user("Eager");
        List<Callable<LoadApi.Response>> tasks = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            tasks.add(() -> api.call("POST", "/api/v1/rooms/join", eager, "{\"roomId\":\"" + room.id() + "\"}"));
        }

        List<LoadApi.Response> responses = LoadApi.race(tasks);

        Stats.report("one user, 30 joins at once", "statuses " + byStatus(responses), slowest(responses));
        assertThat(byStatus(responses)).containsOnlyKeys(200);
        assertThat(jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", room.id())
                .param("user", eager).query(Integer.class).single()).isEqualTo(1);
        assertThat(occupiedSeats(room.id())).isEqualTo(3);
        theServerIsStillWell();
    }

    @Test
    void peopleJoiningWhileTheHostEndsTheRoomGetAnAnswerThatIsTrue() throws Exception {
        Room room = roomWithSeatsTaken(2);
        List<Callable<LoadApi.Response>> tasks = new ArrayList<>();
        for (UUID user : users(40)) {
            tasks.add(() -> api.call("POST", "/api/v1/rooms/join", user, "{\"roomId\":\"" + room.id() + "\"}"));
        }
        tasks.add(() -> api.call("POST", "/api/v1/rooms/" + room.id() + "/end", room.host(), null));

        List<LoadApi.Response> responses = LoadApi.race(tasks);

        Stats.report("40 joins racing the Host's end", "statuses " + byStatus(responses), slowest(responses));
        // Joined, told the room is full (it filled before the end), or told it has ended; never an error of the server.
        assertThat(byStatus(responses).keySet()).isSubsetOf(200, 204, 409, 410);
        assertThat(byStatus(responses)).containsEntry(204, 1L);
        assertThat(jdbc.sql("SELECT status FROM watch_rooms WHERE id = :id").param("id", room.id()).query(String.class).single())
                .isEqualTo("ENDED");
        theServerIsStillWell();
    }

    // Far more callers than the pool of five database connections: some may be refused, but only in a controlled way, and the seat is
    // still given once.
    @Test
    void threeHundredPeopleForOneSeatNeverGetsServerErrorsOtherThanUnavailable() throws Exception {
        Room room = roomWithSeatsTaken(5);
        long since = System.currentTimeMillis();

        List<LoadApi.Response> responses = everyoneJoins(room, users(300));

        Stats.report("300 people for the last seat", "statuses " + byStatus(responses), slowest(responses),
                Stats.serverSummary(environment.samplesSince(since)));
        Map<Integer, Long> statuses = byStatus(responses);
        assertThat(statuses.keySet()).isSubsetOf(200, 409, 503);
        assertThat(statuses.getOrDefault(200, 0L)).isLessThanOrEqualTo(1L);
        assertThat(occupiedSeats(room.id())).isLessThanOrEqualTo(6);
        theServerIsStillWell();
        // After the crowd has gone the room answers normally again.
        assertThat(api.call("GET", "/api/v1/public-rooms/" + room.id(), null, null).status()).isEqualTo(200);
    }

}
