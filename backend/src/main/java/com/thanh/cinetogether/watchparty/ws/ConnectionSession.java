package com.thanh.cinetogether.watchparty.ws;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;

import org.springframework.web.socket.WebSocketSession;

/**
 * One open WebSocket to a room, as the server knows it. It starts unauthenticated (only an AUTH is accepted) and becomes a member's
 * connection once AUTH has attached it, when it gets its {@code connectionId}: the id stored on the membership, which is what tells
 * the one connection that may act for the member from an older one that was replaced.
 */
final class ConnectionSession {

    private final WebSocketSession socket;
    private final UUID roomId;
    private final Instant openedAt;
    // Where the connection comes from (behind the proxy, the client it names), to limit how many sockets one address may keep waiting.
    private final String remoteAddress;

    private volatile UUID userId;
    private volatile UUID connectionId;
    private volatile Instant tokenExpiresAt;
    private volatile Instant lastSeen;
    private volatile Instant lastPingAt;
    // Set when the server has decided to close the socket: nothing more is sent to it, and it is not looked at again.
    private volatile boolean closing;
    // Set when the container reported the socket closed: what was attached for it must be let go, once.
    private volatile boolean closed;

    // {@code socket} is the decorated one, safe to send to from several threads.
    ConnectionSession(WebSocketSession socket, UUID roomId, Instant openedAt) {
        this.socket = socket;
        this.roomId = roomId;
        this.openedAt = openedAt;
        this.remoteAddress = addressOf(socket);
        this.lastSeen = openedAt;
        this.lastPingAt = openedAt;
    }

    private static String addressOf(WebSocketSession socket) {
        InetSocketAddress address = socket.getRemoteAddress();
        return address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
    }

    String remoteAddress() {
        return remoteAddress;
    }

    WebSocketSession socket() {
        return socket;
    }

    String socketId() {
        return socket.getId();
    }

    UUID roomId() {
        return roomId;
    }

    Instant openedAt() {
        return openedAt;
    }

    boolean authenticated() {
        return connectionId != null;
    }

    UUID userId() {
        return userId;
    }

    UUID connectionId() {
        return connectionId;
    }

    Instant tokenExpiresAt() {
        return tokenExpiresAt;
    }

    void authenticate(UUID userId, UUID connectionId, Instant tokenExpiresAt) {
        this.userId = userId;
        this.tokenExpiresAt = tokenExpiresAt;
        this.connectionId = connectionId;
    }

    void renewToken(Instant tokenExpiresAt) {
        this.tokenExpiresAt = tokenExpiresAt;
    }

    Instant lastSeen() {
        return lastSeen;
    }

    void seen(Instant now) {
        this.lastSeen = now;
    }

    Instant lastPingAt() {
        return lastPingAt;
    }

    void pinged(Instant now) {
        this.lastPingAt = now;
    }

    boolean closing() {
        return closing;
    }

    void markClosing() {
        this.closing = true;
    }

    boolean closed() {
        return closed;
    }

    void markClosed() {
        this.closed = true;
    }

}
