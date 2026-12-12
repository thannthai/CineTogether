package com.thanh.cinetogether.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * What the server does when a thing it depends on is slow or gone (docs/development/watch-party-plan.md 6.2e): the movie provider answers
 * slowly or not in time, and the database freezes for a while. It must stay alive, refuse in a controlled way, and work again afterwards.
 */
@Tag("load")
class ResilienceLoadTest {

    private static LoadEnvironment environment;
    private static LoadApi api;
    private static JdbcClient jdbc;
    private static RoomFixtures fixtures;
    private static HttpClient http;

    @BeforeAll
    static void start() {
        environment = LoadEnvironment.shared();
        api = new LoadApi(environment);
        jdbc = environment.jdbc();
        fixtures = new RoomFixtures(jdbc);
        http = HttpClient.newHttpClient();
    }

    @AfterEach
    void everythingIsBackToNormal() {
        environment.providerDelay(0);
        try {
            environment.postgres().getDockerClient().unpauseContainerCmd(environment.postgres().getContainerId()).exec();
        } catch (RuntimeException e) {
            // It was not paused.
        }
    }

    private static Map<Integer, Long> byStatus(List<LoadApi.Response> responses) {
        return responses.stream().collect(Collectors.groupingBy(LoadApi.Response::status, TreeMap::new, Collectors.counting()));
    }

    private static final String CREATE_WITH_MOVIE = "{\"visibility\":\"PRIVATE\",\"selection\":{\"providerKey\":\"kkphim\",\"movieId\":\"load\"}}";

    // Runs the tasks and, meanwhile, asks the server a question that needs the database, again and again: the answers show whether the
    // database pool was kept busy by the tasks.
    private record Probed(List<LoadApi.Response> responses, LoadApi.Response slowestProbe, int probes) {
    }

    private Probed whileProbing(UUID roomToAsk, List<Callable<LoadApi.Response>> tasks) throws Exception {
        List<Long> probeTimes = new ArrayList<>();
        List<LoadApi.Response> probeResponses = new ArrayList<>();
        AtomicBoolean running = new AtomicBoolean(true);
        Thread probe = Thread.startVirtualThread(() -> {
            while (running.get()) {
                LoadApi.Response answer = api.call("GET", "/api/v1/public-rooms/" + roomToAsk, null, null);
                synchronized (probeResponses) {
                    probeResponses.add(answer);
                    probeTimes.add(answer.nanos());
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        List<LoadApi.Response> responses = LoadApi.race(tasks);
        running.set(false);
        probe.join();
        LoadApi.Response slowest = probeResponses.stream().max((a, b) -> Long.compare(a.nanos(), b.nanos())).orElseThrow();
        return new Probed(responses, slowest, probeResponses.size());
    }

    private UUID aPublicRoom() {
        UUID host = fixtures.user("Host");
        UUID roomId = fixtures.room("PUBLIC", host).selection("kkphim", "movie-1", null).insert();
        fixtures.connectedMember(roomId, host, UUID.randomUUID());
        return roomId;
    }

    private List<Callable<LoadApi.Response>> creations(int count) {
        List<Callable<LoadApi.Response>> tasks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID user = fixtures.user("Creator " + i);
            tasks.add(() -> api.call("POST", "/api/v1/rooms", user, CREATE_WITH_MOVIE));
        }
        return tasks;
    }

    @Test
    void aSlowProviderDoesNotUseUpTheDatabasePool() throws Exception {
        environment.providerDelay(3_000);
        UUID room = aPublicRoom();
        long since = System.currentTimeMillis();

        Probed result = whileProbing(room, creations(40));

        Stats.report("40 rooms created while the provider takes 3 s",
                "creations " + byStatus(result.responses()), String.format("a question that needs the database was answered %d times meanwhile; "
                        + "the slowest took %.0f ms", result.probes(), result.slowestProbe().nanos() / 1e6),
                Stats.serverSummary(environment.samplesSince(since)));
        assertThat(byStatus(result.responses())).containsOnlyKeys(201);
        // The 40 creations wait three seconds each for the provider; if they held database connections the pool of five would be gone
        // and the probe would wait for them.
        assertThat(result.slowestProbe().nanos() / 1e6).isLessThan(1_000);
        assertThat(result.slowestProbe().status()).isEqualTo(200);
    }

    @Test
    void aProviderThatDoesNotAnswerInTimeGivesACleanRefusal() throws Exception {
        environment.providerDelay(8_000);
        UUID room = aPublicRoom();

        Probed result = whileProbing(room, creations(40));

        Stats.report("40 rooms created while the provider does not answer in time", "creations " + byStatus(result.responses()),
                String.format("the slowest database question took %.0f ms", result.slowestProbe().nanos() / 1e6));
        assertThat(byStatus(result.responses())).containsOnlyKeys(503);
        assertThat(result.slowestProbe().nanos() / 1e6).isLessThan(1_000);
        assertThat(environment.healthStatus()).isEqualTo(200);
    }

    // The container is paused: its processes freeze and nothing it holds is closed, which is what a database that stops answering looks
    // like to the server. Settings: -Dload.freeze.seconds=12.
    @Test
    void theDatabaseFreezesAndTheServerComesBack() throws Exception {
        int seconds = Integer.parseInt(System.getProperty("load.freeze.seconds", "12"));
        RoomRig rig = RoomRig.seed(fixtures);
        for (int index = 0; index < 3; index++) {
            assertThat(rig.connect(http, environment.port(), index)).isTrue();
        }
        UUID memberToAsk = rig.users.get(1);
        long since = System.currentTimeMillis();

        environment.postgres().getDockerClient().pauseContainerCmd(environment.postgres().getContainerId()).exec();
        long frozenAt = System.nanoTime();
        Thread.sleep(2_000);
        // During the freeze: the Host plays, twenty people ask for the room, and somebody asks whether the server is well.
        rig.hostCommand();
        List<Callable<LoadApi.Response>> questions = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            questions.add(() -> api.call("GET", "/api/v1/rooms/" + rig.roomId, memberToAsk, null));
        }
        Thread asking = Thread.startVirtualThread(() -> {
            try {
                answered = LoadApi.race(questions);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        int healthDuringFreeze = environment.healthStatus();
        int livenessDuringFreeze = environment.livenessStatus();
        boolean aliveDuringFreeze = environment.serverAlive();
        Thread.sleep(Math.max(0, seconds * 1_000L - (System.nanoTime() - frozenAt) / 1_000_000));
        environment.postgres().getDockerClient().unpauseContainerCmd(environment.postgres().getContainerId()).exec();
        long thawedAt = System.nanoTime();

        asking.join();
        int health = -1;
        for (int i = 0; i < 120 && health != 200; i++) {
            health = environment.healthStatus();
            if (health != 200) {
                Thread.sleep(500);
            }
        }
        double recoveredAfter = (System.nanoTime() - thawedAt) / 1e9;
        // Afterwards the room works again: a command of the Host, at the version the room is at now, is accepted, and the question is answered.
        Thread.sleep(3_000);
        rig.host().send("{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"after\",\"payload\":{\"action\":\"SEEK\",\"expectedVersion\":"
                + rig.host().lastVersion + ",\"positionMs\":1000}}");
        boolean hostWorks = false;
        for (int i = 0; i < 40 && !hostWorks; i++) {
            hostWorks = rig.host().ackArrival.containsKey("after");
            if (!hostWorks) {
                Thread.sleep(100);
            }
        }
        LoadApi.Response after = api.call("GET", "/api/v1/rooms/" + rig.roomId, memberToAsk, null);

        Stats.report("the database freezes for " + seconds + " s",
                "while frozen: the server process alive " + aliveDuringFreeze + ", full health answered " + healthDuringFreeze
                        + ", liveness answered " + livenessDuringFreeze + " (-1 means no answer)",
                "the 20 questions about the room: " + byStatus(answered) + String.format(", slowest %.1f s",
                        answered.stream().mapToLong(LoadApi.Response::nanos).max().orElse(0) / 1e9),
                "the Host's socket reported errors: " + rig.host().errorCodes + "; sockets closed meanwhile: "
                        + rig.clients.stream().filter(client -> client.closed.isDone()).count() + " of 3",
                String.format("health was 200 again %.1f s after the database thawed", recoveredAfter),
                "afterwards the room answers with " + after.status(), Stats.serverSummary(environment.samplesSince(since)));

        rig.closeAll();
        assertThat(environment.serverAlive()).isTrue();
        assertThat(health).isEqualTo(200);
        // A question that could not get a connection is told the service is unavailable, never that the server broke.
        assertThat(byStatus(answered).keySet()).isSubsetOf(200, 503);
        // The check the platform restarts the service by must not depend on the database.
        assertThat(livenessDuringFreeze).isEqualTo(200);
        assertThat(after.status()).isEqualTo(200);
        assertThat(hostWorks).isTrue();
    }

    private volatile List<LoadApi.Response> answered = List.of();

}
