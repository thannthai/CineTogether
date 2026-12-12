package com.thanh.cinetogether.load;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.thanh.cinetogether.watchparty.RoomFixtures;

/**
 * One room of six users for the load tests: its rows, its sockets, and what the Host and a talker send, with the moment each message was
 * sent, so that the time every other member waited for it can be worked out afterwards. User 0 is the Host, user 1 is the one who chats.
 */
final class RoomRig {

    static final int SIZE = 6;

    final UUID roomId;
    final List<UUID> users = new ArrayList<>();
    final List<LoadClient> clients = new ArrayList<>();
    // When each message was sent, as System.nanoTime(): by playback version, by request id, by chat text.
    final ConcurrentHashMap<Long, Long> commandSentAt = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Long> requestSentAt = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Long> chatSentAt = new ConcurrentHashMap<>();
    private final AtomicLong expectedVersion = new AtomicLong();
    private final AtomicLong counter = new AtomicLong();

    private RoomRig(UUID roomId) {
        this.roomId = roomId;
    }

    // Rows only: a PRIVATE room with a movie chosen, six reserved seats (ten minutes, so the sweeper leaves them alone while the
    // clients connect), the Host being user 0.
    static RoomRig seed(RoomFixtures fixtures) {
        List<UUID> users = new ArrayList<>();
        for (int i = 0; i < SIZE; i++) {
            users.add(fixtures.user(i == 0 ? "Host" : "Viewer " + i));
        }
        UUID roomId = fixtures.room("PRIVATE", users.get(0)).selection("kkphim", "movie-1", "ep-1").insert();
        users.forEach(user -> fixtures.member(roomId, user, "DISCONNECTED", "10 minutes"));
        RoomRig rig = new RoomRig(roomId);
        rig.users.addAll(users);
        return rig;
    }

    // Opens one socket for a member and waits for the snapshot. False if it did not work in time; the client is kept either way.
    boolean connect(HttpClient http, int port, int index) {
        try {
            LoadClient client = LoadClient.connect(http, port, roomId, users.get(index)).get(30, java.util.concurrent.TimeUnit.SECONDS);
            synchronized (clients) {
                while (clients.size() <= index) {
                    clients.add(null);
                }
                clients.set(index, client);
            }
            client.snapshot.get(30, java.util.concurrent.TimeUnit.SECONDS);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    LoadClient host() {
        return clients.get(0);
    }

    boolean fullyConnected() {
        return clients.size() == SIZE && clients.stream().allMatch(client -> client != null && client.snapshot.isDone()
                && !client.snapshot.isCompletedExceptionally());
    }

    // The Host plays the first time and seeks after that; each accepted command is the next version.
    void hostCommand() {
        long expected = expectedVersion.getAndIncrement();
        String requestId = "h" + expected;
        String command = expected == 0
                ? "{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"action\":\"PLAY\",\"expectedVersion\":0}}"
                : "{\"type\":\"PLAYBACK_COMMAND\",\"requestId\":\"" + requestId + "\",\"payload\":{\"action\":\"SEEK\",\"expectedVersion\":"
                        + expected + ",\"positionMs\":" + (expected * 7_000) + "}}";
        long now = System.nanoTime();
        commandSentAt.put(expected + 1, now);
        requestSentAt.put(requestId, now);
        host().send(command);
    }

    // Viewer 1 says something.
    void chat() {
        String text = "r" + roomId.toString().substring(0, 8) + "-" + counter.incrementAndGet();
        chatSentAt.put(text, System.nanoTime());
        clients.get(1).send("{\"type\":\"CHAT_SEND\",\"requestId\":\"" + text + "\",\"payload\":{\"content\":\"" + text + "\"}}");
    }

    // ---- what was seen ----

    List<Long> acknowledgementTimes() {
        List<Long> times = new ArrayList<>();
        requestSentAt.forEach((requestId, sent) -> {
            Long arrived = host().ackArrival.get(requestId);
            if (arrived != null) {
                times.add(arrived - sent);
            }
        });
        return times;
    }

    // Per viewer (not the Host): the time from the Host's command to the update reaching them.
    List<Long> broadcastTimes() {
        List<Long> times = new ArrayList<>();
        for (int i = 1; i < clients.size(); i++) {
            LoadClient viewer = clients.get(i);
            commandSentAt.forEach((version, sent) -> {
                Long arrived = viewer.playbackArrival.get(version);
                if (arrived != null) {
                    times.add(arrived - sent);
                }
            });
        }
        return times;
    }

    int expectedBroadcasts() {
        return commandSentAt.size() * (clients.size() - 1);
    }

    List<Long> chatTimes() {
        List<Long> times = new ArrayList<>();
        for (int i = 0; i < clients.size(); i++) {
            if (i == 1) {
                continue;
            }
            LoadClient other = clients.get(i);
            chatSentAt.forEach((text, sent) -> {
                Long arrived = other.chatArrival.get(text);
                if (arrived != null) {
                    times.add(arrived - sent);
                }
            });
        }
        return times;
    }

    int expectedChats() {
        return chatSentAt.size() * (clients.size() - 1);
    }

    void closeAll() {
        clients.stream().filter(client -> client != null).forEach(LoadClient::close);
    }

    static Duration patience() {
        return Duration.ofSeconds(30);
    }

}
