package com.thanh.cinetogether.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * Many rooms of six at once, each with a Host who sends a command every two seconds and a viewer who chats every three, in steps of
 * more and more rooms (docs/development/watch-party-plan.md 6.2b). It measures what a viewer waits, and what the server pays for it, to
 * find where it starts to struggle. Settings: {@code -Dload.rooms=10,20,40,80}, {@code -Dload.steady=30} (seconds per step).
 */
@Tag("load")
class ManyRoomsLoadTest {

    private static final long KNEE_BROADCAST_P95_MS = 1_000;

    private static LoadEnvironment environment;
    private static RoomFixtures fixtures;
    private static HttpClient http;

    @BeforeAll
    static void start() {
        environment = LoadEnvironment.shared();
        fixtures = new RoomFixtures(environment.jdbc());
        http = HttpClient.newHttpClient();
    }

    private record Level(int rooms, int connected, int connectFailures, long connectMillis, Stats.Summary acknowledgement, Stats.Summary broadcast,
            Stats.Summary chat, int missingBroadcasts, int missingChats, int errors, int dropped, String server) {

        boolean struggling() {
            return connectFailures > 0 || missingBroadcasts + missingChats > 0 || errors > 0 || dropped > 0
                    || broadcast.count() > 0 && broadcast.p95() > KNEE_BROADCAST_P95_MS;
        }

    }

    @Test
    void rampUpTheNumberOfRooms() throws Exception {
        int[] steps = Arrays.stream(System.getProperty("load.rooms", "10,20,40,80").split(",")).mapToInt(Integer::parseInt).toArray();
        int steady = Integer.parseInt(System.getProperty("load.steady", "30"));
        List<String> lines = new ArrayList<>();
        Level first = null;
        for (int rooms : steps) {
            Level level = runLevel(rooms, steady);
            first = first == null ? level : first;
            lines.add(String.format("%d rooms (%d sockets): connected %d, connect failures %d in %d ms; command acknowledged %s; update to a viewer %s "
                    + "(%d missing); chat to the others %s (%d missing); errors %d, sockets dropped %d; %s%s", rooms, rooms * RoomRig.SIZE,
                    level.connected(), level.connectFailures(), level.connectMillis(), level.acknowledgement(), level.broadcast(),
                    level.missingBroadcasts(), level.chat(), level.missingChats(), level.errors(), level.dropped(), level.server(),
                    level.struggling() ? "  <== STRUGGLING" : ""));
            if (!environment.serverAlive()) {
                lines.add("the server process died; stopping");
                break;
            }
            Thread.sleep(3_000);
        }
        Stats.report("many rooms, step by step (" + steady + " s each)", lines.toArray(String[]::new));
        assertThat(environment.serverAlive()).isTrue();
        // The smallest step must be clean: if it is not, something is broken rather than merely slow.
        assertThat(first.connectFailures()).isZero();
        assertThat(first.errors()).isZero();
        assertThat(first.missingBroadcasts()).isZero();
    }

    private Level runLevel(int rooms, int steadySeconds) throws Exception {
        List<RoomRig> rigs = new ArrayList<>();
        for (int i = 0; i < rooms; i++) {
            rigs.add(RoomRig.seed(fixtures));
        }

        // Everybody connects, a few dozen at a time, as people arrive over a short while.
        long connectStart = System.nanoTime();
        int failures = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(40)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (RoomRig rig : rigs) {
                for (int index = 0; index < RoomRig.SIZE; index++) {
                    int user = index;
                    results.add(pool.submit(() -> rig.connect(http, environment.port(), user)));
                }
            }
            for (Future<Boolean> result : results) {
                failures += result.get() ? 0 : 1;
            }
        }
        long connectMillis = (System.nanoTime() - connectStart) / 1_000_000;
        List<RoomRig> working = rigs.stream().filter(RoomRig::fullyConnected).toList();

        // Steady work: each room's Host and talker, at their own offsets.
        long since = System.currentTimeMillis();
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(8);
        Random random = new Random(7);
        for (RoomRig rig : working) {
            scheduler.scheduleAtFixedRate(rig::hostCommand, random.nextInt(2_000), 2_000, TimeUnit.MILLISECONDS);
            scheduler.scheduleAtFixedRate(rig::chat, random.nextInt(3_000), 3_000, TimeUnit.MILLISECONDS);
        }
        Thread.sleep(steadySeconds * 1_000L);
        scheduler.shutdown();
        scheduler.awaitTermination(5, TimeUnit.SECONDS);
        Thread.sleep(3_000);
        String server = Stats.serverSummary(environment.samplesSince(since));

        List<Long> acknowledgements = new ArrayList<>();
        List<Long> broadcasts = new ArrayList<>();
        List<Long> chats = new ArrayList<>();
        int expectedBroadcasts = 0;
        int expectedChats = 0;
        int errors = 0;
        int dropped = 0;
        for (RoomRig rig : working) {
            acknowledgements.addAll(rig.acknowledgementTimes());
            broadcasts.addAll(rig.broadcastTimes());
            chats.addAll(rig.chatTimes());
            expectedBroadcasts += rig.expectedBroadcasts();
            expectedChats += rig.expectedChats();
            errors += rig.clients.stream().mapToInt(client -> client.errorCodes.size()).sum();
            dropped += (int) rig.clients.stream().filter(client -> client.closed.isDone()).count();
        }
        rigs.forEach(RoomRig::closeAll);
        return new Level(rooms, working.size() * RoomRig.SIZE, failures, connectMillis, Stats.summarize(acknowledgements),
                Stats.summarize(broadcasts), Stats.summarize(chats), expectedBroadcasts - broadcasts.size(), expectedChats - chats.size(),
                errors, dropped, server);
    }

}
