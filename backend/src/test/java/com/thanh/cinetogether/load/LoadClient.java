package com.thanh.cinetogether.load;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One viewer's WebSocket, light enough to open hundreds of them. It keeps the moment (in {@link System#nanoTime()}) every message that
 * matters arrived, so a test can tell how long a command took to reach each viewer.
 */
final class LoadClient implements WebSocket.Listener {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    final UUID userId;
    // When each playback version, each chat text and each acknowledged request reached this client.
    final ConcurrentHashMap<Long, Long> playbackArrival = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Long> chatArrival = new ConcurrentHashMap<>();
    final ConcurrentHashMap<String, Long> ackArrival = new ConcurrentHashMap<>();
    final ConcurrentLinkedQueue<String> errorCodes = new ConcurrentLinkedQueue<>();
    final AtomicInteger messages = new AtomicInteger();
    final CompletableFuture<Void> snapshot = new CompletableFuture<>();
    final CompletableFuture<Integer> closed = new CompletableFuture<>();
    volatile long lastVersion = -1;
    volatile String lastPlaybackStatus;
    private volatile WebSocket socket;
    private final StringBuilder partial = new StringBuilder();
    private CompletableFuture<WebSocket> lastSend = CompletableFuture.completedFuture(null);

    private LoadClient(UUID userId) {
        this.userId = userId;
    }

    // Opens the socket and sends AUTH; the returned client has its snapshot when {@link #snapshot} is done.
    static CompletableFuture<LoadClient> connect(HttpClient http, int port, UUID roomId, UUID userId) {
        LoadClient client = new LoadClient(userId);
        return http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15))
                .buildAsync(URI.create("ws://localhost:" + port + "/ws/rooms/" + roomId), client).thenApply(socket -> {
                    client.socket = socket;
                    client.send("{\"type\":\"AUTH\",\"requestId\":\"auth\",\"payload\":{\"accessToken\":\""
                            + LoadServerConfig.tokenFor(userId) + "\"}}");
                    return client;
                });
    }

    // Messages go one after the other: the JDK allows only one send at a time.
    synchronized void send(String json) {
        if (socket == null || socket.isOutputClosed()) {
            return;
        }
        lastSend = lastSend.handle((ignored, failure) -> null).thenCompose(ignored -> socket.sendText(json, true));
    }

    void close() {
        WebSocket current = socket;
        if (current != null && !current.isOutputClosed()) {
            current.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        }
    }

    boolean isOpen() {
        return socket != null && !socket.isInputClosed() && !closed.isDone();
    }

    // ---- what arrives ----

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        partial.append(data);
        if (last) {
            long arrived = System.nanoTime();
            String text = partial.toString();
            partial.setLength(0);
            try {
                handle(JSON.readTree(text), arrived);
            } catch (RuntimeException e) {
                errorCodes.add("UNREADABLE");
            }
        }
        webSocket.request(1);
        return null;
    }

    private void handle(JsonNode message, long arrived) {
        messages.incrementAndGet();
        JsonNode payload = message.path("payload");
        switch (message.path("type").stringValue()) {
            case "ROOM_SNAPSHOT" -> {
                lastVersion = payload.path("playback").path("version").longValue();
                lastPlaybackStatus = payload.path("playback").path("status").stringValue();
                snapshot.complete(null);
            }
            case "PLAYBACK_UPDATED" -> {
                lastVersion = payload.path("version").longValue();
                lastPlaybackStatus = payload.path("status").stringValue();
                playbackArrival.put(lastVersion, arrived);
            }
            case "CHAT_MESSAGE" -> chatArrival.put(payload.path("content").stringValue(), arrived);
            case "COMMAND_ACK" -> ackArrival.put(message.path("requestId").stringValue(), arrived);
            case "ERROR" -> errorCodes.add(payload.path("code").stringValue());
            default -> {
            }
        }
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        closed.complete(statusCode);
        snapshot.completeExceptionally(new IllegalStateException("closed " + statusCode));
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        closed.complete(-1);
        snapshot.completeExceptionally(error);
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        webSocket.request(1);
    }

}
