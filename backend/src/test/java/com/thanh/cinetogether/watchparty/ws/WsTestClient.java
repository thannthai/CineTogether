package com.thanh.cinetogether.watchparty.ws;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A real WebSocket client for the tests: it opens the room socket, sends messages, and keeps what it receives so a test can wait for it. */
final class WsTestClient implements AutoCloseable {

    static final Duration PATIENCE = Duration.ofSeconds(5);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final WebSocketSession session;
    private final LinkedBlockingQueue<JsonNode> received;
    // Messages passed over by a wait for another type: kept, so a later wait for them still finds them.
    private final List<JsonNode> passedOver = new ArrayList<>();
    private final CompletableFuture<CloseStatus> closed;

    private WsTestClient(WebSocketSession session, LinkedBlockingQueue<JsonNode> received, CompletableFuture<CloseStatus> closed) {
        this.session = session;
        this.received = received;
        this.closed = closed;
    }

    static WsTestClient connect(int port, UUID roomId) throws Exception {
        return connect(port, roomId.toString(), null);
    }

    // {@code origin} is the page a browser would say it was opened from; null sends none, as a program does.
    static WsTestClient connect(int port, String roomPath, String origin) throws Exception {
        LinkedBlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();
        CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        TextWebSocketHandler handler = new TextWebSocketHandler() {

            @Override
            protected void handleTextMessage(WebSocketSession session, TextMessage message) {
                received.add(JSON.readTree(message.getPayload()));
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
                closed.complete(status);
            }

        };
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        if (origin != null) {
            headers.setOrigin(origin);
        }
        WebSocketSession session = new StandardWebSocketClient()
                .execute(handler, headers, URI.create("ws://localhost:" + port + "/ws/rooms/" + roomPath))
                .get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
        return new WsTestClient(session, received, closed);
    }

    void send(String json) throws Exception {
        session.sendMessage(new TextMessage(json));
    }

    void auth(String token, String requestId) throws Exception {
        send("{\"type\":\"AUTH\",\"requestId\":\"" + requestId + "\",\"payload\":{\"accessToken\":\"" + token + "\"}}");
    }

    // The next message, whatever it is (the ones passed over by earlier waits first).
    JsonNode next() throws Exception {
        if (!passedOver.isEmpty()) {
            return passedOver.remove(0);
        }
        JsonNode message = received.poll(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
        if (message == null) {
            throw new AssertionError("No message arrived within " + PATIENCE);
        }
        return message;
    }

    // The next message of this type. Others that come first (a broadcast, say) are not lost: they stay for the waits that follow.
    JsonNode awaitType(String type) throws Exception {
        JsonNode kept = takePassedOver(type);
        if (kept != null) {
            return kept;
        }
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        while (System.nanoTime() < deadline) {
            JsonNode message = received.poll(100, TimeUnit.MILLISECONDS);
            if (message == null) {
                continue;
            }
            if (type.equals(message.path("type").stringValue())) {
                return message;
            }
            passedOver.add(message);
        }
        List<String> types = passedOver.stream().map(message -> message.path("type").stringValue()).toList();
        throw new AssertionError("No " + type + " arrived within " + PATIENCE + "; others received: " + types);
    }

    private JsonNode takePassedOver(String type) {
        for (Iterator<JsonNode> it = passedOver.iterator(); it.hasNext();) {
            JsonNode message = it.next();
            if (type.equals(message.path("type").stringValue())) {
                it.remove();
                return message;
            }
        }
        return null;
    }

    // True if a message of this type arrives in the time given: used to show that something was (not) sent.
    boolean receivesType(String type, Duration time) throws Exception {
        if (passedOver.stream().anyMatch(message -> type.equals(message.path("type").stringValue()))) {
            return true;
        }
        long deadline = System.nanoTime() + time.toNanos();
        while (System.nanoTime() < deadline) {
            JsonNode message = received.poll(50, TimeUnit.MILLISECONDS);
            if (message == null) {
                continue;
            }
            if (type.equals(message.path("type").stringValue())) {
                passedOver.add(message);
                return true;
            }
            passedOver.add(message);
        }
        return false;
    }

    CloseStatus awaitClose() throws Exception {
        try {
            return closed.get(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new AssertionError("The socket was not closed within " + PATIENCE);
        }
    }

    boolean isClosed() {
        return closed.isDone();
    }

    @Override
    public void close() throws Exception {
        if (session.isOpen()) {
            session.close();
        }
    }

}
