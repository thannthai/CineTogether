package com.thanh.cinetogether.load;

import java.util.ArrayList;
import java.util.Collections;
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
 * How a server with very little CPU answers, from its first request on: a run of single joins one after the other (the first ones meet a cold
 * JVM) showing how the answers get faster as the server warms up, then many people for one seat once it is warm. Meant for
 * {@code -Dload.server.docker=true} (a container with a tenth of a processor, like the free plan of Render); it says what it saw and asserts
 * nothing about the speed, since on a developer machine the numbers are of no interest.
 */
@Tag("load")
class SmallPlanLoadTest {

    private static final int SINGLE_JOINS = Integer.getInteger("load.small.singles", 40);
    // The run of single joins stops after this long, however many are left: at the worst speed each could take a minute.
    private static final long SINGLES_BUDGET_MILLIS = Long.getLong("load.small.budget.seconds", 300L) * 1000;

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

    private UUID publicRoomWithFreeSeats(int taken) {
        UUID host = fixtures.user("Host");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", null).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        for (int i = 1; i < taken; i++) {
            fixtures.connectedMember(roomId, fixtures.user("Member " + i), UUID.randomUUID());
        }
        return roomId;
    }

    private static long percentile(List<Long> sorted, int percent) {
        return sorted.isEmpty() ? 0 : sorted.get(Math.min(sorted.size() - 1, sorted.size() * percent / 100));
    }

    private static String describe(List<Long> millis) {
        List<Long> sorted = new ArrayList<>(millis);
        Collections.sort(sorted);
        return String.format("n=%d p50=%d p95=%d max=%d ms", sorted.size(), percentile(sorted, 50), percentile(sorted, 95),
                sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1));
    }

    private static Map<Integer, Long> byStatus(List<LoadApi.Response> responses) {
        return responses.stream().collect(Collectors.groupingBy(LoadApi.Response::status, TreeMap::new, Collectors.counting()));
    }

    @Test
    void theAnswersOfASmallServerFromItsFirstRequestOnAndThenAContestForTheLastSeat() throws Exception {
        UUID room = publicRoomWithFreeSeats(1);
        List<Long> millis = new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();
        long started = System.currentTimeMillis();
        for (int i = 0; i < SINGLE_JOINS && System.currentTimeMillis() - started < SINGLES_BUDGET_MILLIS; i++) {
            LoadApi.Response response = api.call("POST", "/api/v1/rooms/join", fixtures.user("Single " + i), "{\"roomId\":\"" + room + "\"}");
            millis.add(response.nanos() / 1_000_000);
            statuses.add(response.status());
        }
        String first = millis.subList(0, Math.min(3, millis.size())).toString();
        Stats.report("one join after another from the first request (" + millis.size() + " of " + SINGLE_JOINS + " done)",
                "the first three answers: " + first + " ms",
                "joins 4 to 10: " + describe(millis.subList(Math.min(3, millis.size()), Math.min(10, millis.size()))),
                "joins 11 to 40: " + describe(millis.subList(Math.min(10, millis.size()), millis.size())),
                "statuses " + statuses.stream().collect(Collectors.groupingBy(s -> s, TreeMap::new, Collectors.counting())));

        UUID lastSeat = publicRoomWithFreeSeats(5);
        long since = System.currentTimeMillis();
        List<Callable<LoadApi.Response>> contenders = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            UUID user = fixtures.user("Contender " + i);
            contenders.add(() -> api.call("POST", "/api/v1/rooms/join", user, "{\"roomId\":\"" + lastSeat + "\"}"));
        }
        List<LoadApi.Response> responses = LoadApi.race(contenders);
        List<Long> answers = responses.stream().map(response -> response.nanos() / 1_000_000).toList();
        Stats.report("300 people for the last seat, after the warm-up", "statuses " + byStatus(responses), "answers " + describe(answers),
                Stats.serverSummary(environment.samplesSince(since)));
    }

}
