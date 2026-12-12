package com.thanh.cinetogether.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * One member stops reading while the room is busy (docs/development/watch-party-plan.md 6.2c). The server sends from the thread that
 * caused the event and waits up to five seconds for a socket that is full: the question is who waits meanwhile, the others of that room or
 * also the other rooms, and how long it lasts. Setting: {@code -Dload.slow.seconds=90} (how long to keep the room busy).
 */
@Tag("load")
class SlowConsumerLoadTest {

    private static LoadEnvironment environment;
    private static RoomFixtures fixtures;
    private static JdbcClient jdbc;
    private static HttpClient http;

    @BeforeAll
    static void start() {
        environment = LoadEnvironment.shared();
        jdbc = environment.jdbc();
        fixtures = new RoomFixtures(jdbc);
        http = HttpClient.newHttpClient();
    }

    private static String bigChat(String text) {
        String content = text + "-" + "x".repeat(900);
        return "{\"type\":\"CHAT_SEND\",\"requestId\":\"" + text + "\",\"payload\":{\"content\":\"" + content + "\"}}";
    }

    private String statusOf(UUID roomId, UUID userId) {
        return jdbc.sql("SELECT status FROM room_memberships WHERE room_id = :room AND user_id = :user").param("room", roomId).param("user", userId)
                .query(String.class).single();
    }

    @Test
    void aMemberWhoStopsReadingDoesNotStallTheOtherRooms() throws Exception {
        int seconds = Integer.parseInt(System.getProperty("load.slow.seconds", "90"));
        // Room A has five normal sockets and one that never reads; rooms B and C are normal bystanders.
        RoomRig busy = RoomRig.seed(fixtures);
        RoomRig bystanderOne = RoomRig.seed(fixtures);
        RoomRig bystanderTwo = RoomRig.seed(fixtures);
        for (int index = 0; index < 5; index++) {
            assertThat(busy.connect(http, environment.port(), index)).isTrue();
        }
        for (RoomRig bystander : List.of(bystanderOne, bystanderTwo)) {
            for (int index = 0; index < RoomRig.SIZE; index++) {
                assertThat(bystander.connect(http, environment.port(), index)).isTrue();
            }
        }
        UUID slowUser = busy.users.get(5);
        long started = System.currentTimeMillis();
        Long closedAfterMillis = null;
        try (SlowSocket slow = new SlowSocket(environment.port(), busy.roomId, slowUser)) {
            Thread.sleep(500);
            assertThat(statusOf(busy.roomId, slowUser)).isEqualTo("CONNECTED");

            // Room A: four members chat as fast as the limit allows (5 a second each, almost 1 KB), and the Host sends a command every half
            // second. The bystanders only get the Host's commands.
            ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(6);
            for (RoomRig rig : List.of(busy, bystanderOne, bystanderTwo)) {
                scheduler.scheduleAtFixedRate(rig::hostCommand, 100, 500, TimeUnit.MILLISECONDS);
            }
            for (int index = 1; index < 5; index++) {
                LoadClient chatter = busy.clients.get(index);
                scheduler.scheduleAtFixedRate(() -> chatter.send(bigChat("s" + System.nanoTime())), 50 * index, 200, TimeUnit.MILLISECONDS);
            }
            long deadline = System.currentTimeMillis() + seconds * 1_000L;
            while (System.currentTimeMillis() < deadline && closedAfterMillis == null) {
                Thread.sleep(250);
                if (!statusOf(busy.roomId, slowUser).equals("CONNECTED")) {
                    closedAfterMillis = System.currentTimeMillis() - started;
                }
            }
            // A little longer, to see the room after the slow socket has been dropped.
            Thread.sleep(5_000);
            scheduler.shutdown();
            scheduler.awaitTermination(5, TimeUnit.SECONDS);
            Thread.sleep(2_000);
        }

        Stats.Summary roomA = Stats.summarize(busy.broadcastTimes());
        Stats.Summary roomB = Stats.summarize(bystanderOne.broadcastTimes());
        Stats.Summary roomC = Stats.summarize(bystanderTwo.broadcastTimes());
        Stats.report("a member who stops reading",
                closedAfterMillis == null ? "the slow socket was NOT dropped within " + seconds + " s"
                        : "the server dropped the slow socket after " + closedAfterMillis / 1000.0 + " s",
                "update to the other members of the busy room: " + roomA, "update in bystander room 1: " + roomB,
                "update in bystander room 2: " + roomC, "missing updates: busy room " + (busy.expectedBroadcasts() - busy.broadcastTimes().size())
                        + ", bystanders " + (bystanderOne.expectedBroadcasts() - bystanderOne.broadcastTimes().size()) + " and "
                        + (bystanderTwo.expectedBroadcasts() - bystanderTwo.broadcastTimes().size()),
                Stats.serverSummary(environment.samplesSince(started)));

        busy.closeAll();
        bystanderOne.closeAll();
        bystanderTwo.closeAll();
        assertThat(environment.serverAlive()).isTrue();
        assertThat(environment.healthStatus()).isEqualTo(200);
        assertThat(closedAfterMillis).as("the server must drop a socket that cannot keep up").isNotNull();
        // The bystanders are other rooms: nothing a member of room A does may delay them by seconds.
        assertThat(roomB.p99()).isLessThan(1_000);
        assertThat(roomC.p99()).isLessThan(1_000);
    }

}
