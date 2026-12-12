package com.thanh.cinetogether.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * The server is killed with every room in use and starts again; every client then reconnects the way the web app does, with a growing delay
 * (docs/development/watch-party-plan.md 6.2d). This is what happens at each deploy or restart of the free hosting plan. It shows how long it
 * takes for everybody to be back, whether anybody loses their seat, and what the burst of reconnections costs the database.
 * Setting: {@code -Dload.storm.rooms=30}.
 */
@Tag("load")
class ReconnectStormLoadTest {

    // The delays of the web app (frontend lib/backoff): 1, 2, 4, 8 and then 15 seconds, with some random spread.
    private static long delayMillis(int attempt, Random random) {
        long base = new long[] { 1_000, 2_000, 4_000, 8_000, 15_000 }[Math.min(attempt, 4)];
        return (long) (base * (0.75 + random.nextDouble() * 0.5));
    }

    private static LoadEnvironment environment;
    private static JdbcClient jdbc;
    private static RoomFixtures fixtures;
    private static HttpClient http;

    @BeforeAll
    static void start() {
        environment = LoadEnvironment.shared();
        jdbc = environment.jdbc();
        fixtures = new RoomFixtures(jdbc);
        http = HttpClient.newHttpClient();
    }

    @Test
    void everybodyIsBackAfterTheServerRestarts() throws Exception {
        int rooms = Integer.parseInt(System.getProperty("load.storm.rooms", "30"));
        List<RoomRig> rigs = new ArrayList<>();
        for (int i = 0; i < rooms; i++) {
            rigs.add(RoomRig.seed(fixtures));
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(40)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (RoomRig rig : rigs) {
                for (int index = 0; index < RoomRig.SIZE; index++) {
                    int user = index;
                    results.add(pool.submit(() -> rig.connect(http, environment.port(), user)));
                }
            }
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        }
        // Every Host starts the movie, so the restart interrupts rooms that are playing.
        rigs.forEach(RoomRig::hostCommand);
        Thread.sleep(2_000);

        // The restart: the process is killed (no goodbye to anybody) and a new one starts on the same port and database.
        AtomicInteger back = new AtomicInteger();
        ConcurrentLinkedQueue<Long> backAfterNanos = new ConcurrentLinkedQueue<>();
        long[] serverUpAt = new long[1];
        serverUpAt[0] = Long.MAX_VALUE;
        ExecutorService reconnecting = Executors.newVirtualThreadPerTaskExecutor();
        List<Future<?>> waiting = new ArrayList<>();
        for (RoomRig rig : rigs) {
            for (int index = 0; index < RoomRig.SIZE; index++) {
                int user = index;
                waiting.add(reconnecting.submit(() -> {
                    Random random = new Random(user * 31L + rig.roomId.hashCode());
                    rig.clients.get(user).closed.join();
                    for (int attempt = 0; attempt < 40; attempt++) {
                        try {
                            Thread.sleep(delayMillis(attempt, random));
                            LoadClient fresh = LoadClient.connect(http, environment.port(), rig.roomId, rig.users.get(user)).get(10, TimeUnit.SECONDS);
                            fresh.snapshot.get(10, TimeUnit.SECONDS);
                            rig.clients.set(user, fresh);
                            backAfterNanos.add(System.nanoTime());
                            back.incrementAndGet();
                            return;
                        } catch (Exception e) {
                            // Not yet: the server is not up, or is busy. Try again after the next delay.
                        }
                    }
                }));
            }
        }
        long killedAt = System.nanoTime();
        environment.restartServer();
        long upAt = System.nanoTime();
        long since = System.currentTimeMillis();
        for (Future<?> future : waiting) {
            future.get(180, TimeUnit.SECONDS);
        }
        reconnecting.shutdown();
        long allBackNanos = backAfterNanos.stream().mapToLong(Long::longValue).max().orElse(upAt);
        List<Long> afterUp = backAfterNanos.stream().map(at -> Math.max(0, at - upAt)).toList();

        int connected = jdbc.sql("SELECT count(*) FROM room_memberships WHERE status = 'CONNECTED' AND room_id IN (:rooms)")
                .param("rooms", rigs.stream().map(rig -> rig.roomId).toList()).query(Integer.class).single();
        int hostsKept = jdbc.sql("SELECT count(*) FROM watch_rooms WHERE id IN (:rooms) AND status = 'ACTIVE' AND host_user_id = "
                + "(SELECT user_id FROM room_memberships m WHERE m.room_id = watch_rooms.id ORDER BY joined_at, id LIMIT 1)")
                .param("rooms", rigs.stream().map(rig -> rig.roomId).toList()).query(Integer.class).single();
        int paused = jdbc.sql("SELECT count(*) FROM room_playback_states WHERE room_id IN (:rooms) AND status = 'PAUSED'")
                .param("rooms", rigs.stream().map(rig -> rig.roomId).toList()).query(Integer.class).single();
        int lostSeats = jdbc.sql("SELECT count(*) FROM room_memberships WHERE room_id IN (:rooms) AND status NOT IN ('CONNECTED')")
                .param("rooms", rigs.stream().map(rig -> rig.roomId).toList()).query(Integer.class).single();

        Stats.report("the server restarts with " + rooms + " rooms (" + rooms * RoomRig.SIZE + " sockets) in use",
                "the new server was healthy after " + (upAt - killedAt) / 1_000_000_000 + " s",
                "reconnected: " + back.get() + " of " + rooms * RoomRig.SIZE + "; time from healthy to back " + Stats.summarize(afterUp),
                "everybody was back " + Math.max(0, allBackNanos - upAt) / 1_000_000_000.0 + " s after the server was healthy",
                "in the database afterwards: " + connected + " members CONNECTED, " + lostSeats + " seats not connected, " + paused
                        + " rooms PAUSED (they were playing), " + hostsKept + " rooms whose Host is the first member",
                Stats.serverSummary(environment.samplesSince(since)));

        rigs.forEach(RoomRig::closeAll);
        assertThat(environment.healthStatus()).isEqualTo(200);
        assertThat(back.get()).isEqualTo(rooms * RoomRig.SIZE);
        assertThat(lostSeats).isZero();
        assertThat(paused).isEqualTo(rooms);
    }

}
