package com.thanh.cinetogether.watchparty.ws;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.thanh.cinetogether.watchparty.application.AttachedConnection;
import com.thanh.cinetogether.watchparty.application.ChatMessage;
import com.thanh.cinetogether.watchparty.application.RoomChat;
import com.thanh.cinetogether.watchparty.application.RoomSnapshot;
import com.thanh.cinetogether.watchparty.application.Rooms;
import com.thanh.cinetogether.watchparty.domain.chat.InvalidChatMessageException;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidPlaybackCommandException;
import com.thanh.cinetogether.watchparty.domain.playback.InvalidSelectionException;
import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackCommand;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.playback.StalePlaybackVersionException;
import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;
import com.thanh.cinetogether.watchparty.domain.room.HostOnlyException;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomBusyException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.SelectionCheckUnavailableException;
import com.thanh.cinetogether.watchparty.domain.room.SessionReplacedException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The room WebSocket (api.md §3). A connection is opened on {@code /ws/rooms/{roomId}}; its first message must be AUTH, which checks the
 * token and attaches the connection to the member's seat; after that it may ask for the snapshot and, as the Host, send playback commands.
 * Everything that changes a room goes through {@link Rooms}, under the room lock; this class only reads messages and answers.
 */
@Component
class RoomSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(RoomSocketHandler.class);

    // A client that does not take what it is sent for this long, or falls this far behind, is closed instead of holding the sender.
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_LIMIT_BYTES = 256 * 1024;
    private static final Duration FALLBACK_TOKEN_LIFE = Duration.ofHours(1);

    private final Rooms rooms;
    private final RoomChat chat;
    private final RoomConnections connections;
    private final SocketMessenger messenger;
    private final JwtDecoder jwtDecoder;
    private final JsonMapper json;
    private final WebSocketProperties properties;
    private final Clock clock;
    private final FixedWindowRateLimiter messageLimiter;

    private final DetachRetries detachRetries;

    RoomSocketHandler(Rooms rooms, RoomChat chat, RoomConnections connections, SocketMessenger messenger, JwtDecoder jwtDecoder, JsonMapper json,
                      WebSocketProperties properties, Clock clock, DetachRetries detachRetries) {
        this.rooms = rooms;
        this.chat = chat;
        this.connections = connections;
        this.messenger = messenger;
        this.jwtDecoder = jwtDecoder;
        this.json = json;
        this.properties = properties;
        this.clock = clock;
        this.detachRetries = detachRetries;
        this.messageLimiter = new FixedWindowRateLimiter(properties.maxMessages(), properties.messageWindow());
    }

    // ---- the life of a connection ----

    @Override
    public void afterConnectionEstablished(WebSocketSession socket) throws Exception {
        UUID roomId = roomIdOf(socket.getUri());
        if (roomId == null) {
            socket.close(CloseStatus.BAD_DATA.withReason("Invalid room id"));
            return;
        }
        int sizeLimit = (int) properties.maxMessageSize().toBytes();
        socket.setTextMessageSizeLimit(sizeLimit);
        socket.setBinaryMessageSizeLimit(sizeLimit);
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(socket, SEND_TIME_LIMIT_MS, SEND_BUFFER_LIMIT_BYTES);
        ConnectionSession session = new ConnectionSession(safe, roomId, Instant.now(clock));
        if (!connections.addPending(session, properties.maxPending(), properties.maxPendingPerAddress())) {
            // 1008, a limit of the service; the newer 1013 is not understood by every WebSocket client.
            socket.close(CloseStatus.POLICY_VIOLATION.withReason("Too many connections waiting to authenticate"));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession socket, TextMessage message) {
        ConnectionSession session = connections.bySocket(socket.getId()).orElse(null);
        if (session == null || session.closing()) {
            return;
        }
        Instant now = Instant.now(clock);
        session.seen(now);

        FixedWindowRateLimiter.Decision decision = messageLimiter.check(socket.getId(), now);
        if (!decision.allowed()) {
            messenger.error(session, null, "RATE_LIMITED", "Too many messages. Try again in " + decision.retryAfterSeconds() + " seconds.", null);
            return;
        }

        Inbound inbound;
        try {
            inbound = Inbound.parse(json, message.getPayload(), session.roomId());
        } catch (BadMessageException e) {
            messenger.error(session, null, "VALIDATION_ERROR", e.getMessage(), null);
            if (!session.authenticated()) {
                messenger.close(session, CloseStatus.POLICY_VIOLATION);
            }
            return;
        }
        try {
            dispatch(session, inbound, now);
        } catch (RuntimeException e) {
            reply(session, inbound.requestId(), e);
        }
    }

    @Override
    protected void handlePongMessage(WebSocketSession socket, PongMessage message) {
        connections.bySocket(socket.getId()).ifPresent(session -> session.seen(Instant.now(clock)));
    }

    @Override
    public void handleTransportError(WebSocketSession socket, Throwable exception) {
        log.debug("Transport error on a room socket: {}", exception.toString());
        connections.bySocket(socket.getId()).ifPresent(session -> messenger.close(session, CloseStatus.SERVER_ERROR));
    }

    // The socket is closed, by the client, the network, or us. The member keeps the slot for the grace period, but only if this was still
    // their current connection (the room checks the connection id), so the late close of a replaced one changes nothing.
    @Override
    public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
        connections.bySocket(socket.getId()).ifPresent(session -> {
            session.markClosing();
            session.markClosed();
            connections.forget(session);
            if (session.authenticated()) {
                detach(session);
            }
        });
    }

    private void detach(ConnectionSession session) {
        try {
            rooms.detach(session.userId(), session.roomId(), session.connectionId());
        } catch (RuntimeException e) {
            // The member must not stay CONNECTED for ever: the release is tried again until it works (DetachRetries).
            log.warn("Could not release the connection of a member of room {}; it will be tried again", session.roomId(), e);
            detachRetries.remember(session.userId(), session.roomId(), session.connectionId());
        }
    }

    // ---- the messages ----

    private void dispatch(ConnectionSession session, Inbound inbound, Instant now) {
        if (!session.authenticated()) {
            if (!"AUTH".equals(inbound.type())) {
                messenger.error(session, inbound.requestId(), "AUTH_FAILED", "AUTH must be the first message.", null);
                messenger.close(session, CloseStatus.POLICY_VIOLATION);
                return;
            }
            authenticate(session, inbound, now);
            return;
        }
        // A token that ran out is renewed by a new AUTH on this socket; anything else is refused and the socket closed (api.md §3.5).
        if (!"AUTH".equals(inbound.type()) && !now.isBefore(session.tokenExpiresAt())) {
            messenger.error(session, inbound.requestId(), "TOKEN_EXPIRED", "The access token has expired. Send AUTH with a new one.", null);
            messenger.close(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        switch (inbound.type()) {
            case "AUTH" -> renew(session, inbound, now);
            case "STATE_REQUEST" -> {
                RoomSnapshot snapshot = rooms.snapshot(session.userId(), session.roomId());
                messenger.send(session, "ROOM_SNAPSHOT", inbound.requestId(), snapshot);
            }
            case "PLAYBACK_COMMAND" -> {
                PlaybackCommand command = parseCommand(inbound.payload());
                PlaybackState state = rooms.playbackCommand(session.userId(), session.roomId(), session.connectionId(), command);
                messenger.send(session, "COMMAND_ACK", inbound.requestId(), Map.of("version", state.version()));
            }
            case "CHAT_SEND" -> {
                JsonNode content = inbound.payload().path("content");
                if (!content.isString()) {
                    throw new BadMessageException("content is required and must be text.");
                }
                ChatMessage message = chat.send(session.userId(), session.roomId(), session.connectionId(), content.stringValue());
                messenger.send(session, "COMMAND_ACK", inbound.requestId(), Map.of("messageId", message.id()));
            }
            default -> messenger.error(session, inbound.requestId(), "UNKNOWN_MESSAGE_TYPE", "Unknown message type.", null);
        }
    }

    // The first AUTH: check the token, then attach the connection to the member's seat under the room lock (3.3). The connection is put in
    // the book before the attachment, so nothing that happens to the room after the snapshot is missed; it is taken out again if refused.
    private void authenticate(ConnectionSession session, Inbound inbound, Instant now) {
        Jwt jwt = decode(session, inbound);
        if (jwt == null) {
            return;
        }
        UUID userId = userOf(jwt);
        if (userId == null) {
            authFailed(session, inbound.requestId());
            return;
        }
        UUID connectionId = UUID.randomUUID();
        Instant expiresAt = jwt.getExpiresAt() != null ? jwt.getExpiresAt() : now.plus(FALLBACK_TOKEN_LIFE);
        connections.authenticated(session, userId, connectionId, expiresAt);

        AttachedConnection attached;
        try {
            attached = rooms.attach(userId, session.roomId(), connectionId);
        } catch (RuntimeException e) {
            connections.forget(session);
            reply(session, inbound.requestId(), e, true);
            return;
        }
        // The same member was connected from another device: that connection is told, and closed.
        if (attached.replacedConnectionId() != null) {
            connections.byConnection(attached.replacedConnectionId()).ifPresent(old -> {
                messenger.send(old, "SESSION_REPLACED", null, Map.of());
                messenger.close(old, CloseStatus.POLICY_VIOLATION.withReason("Replaced by another connection"));
            });
        }
        messenger.send(session, "ROOM_SNAPSHOT", inbound.requestId(), attached.snapshot());
        // The socket may have closed while the attachment was being made; its close came too early to release it, so do it now.
        if (session.closed()) {
            detach(session);
        }
    }

    // A later AUTH on an authenticated socket only renews the token (api.md §3.3); it cannot change whose connection this is.
    private void renew(ConnectionSession session, Inbound inbound, Instant now) {
        Jwt jwt = decode(session, inbound);
        if (jwt == null) {
            return;
        }
        if (!session.userId().equals(userOf(jwt))) {
            authFailed(session, inbound.requestId());
            return;
        }
        session.renewToken(jwt.getExpiresAt() != null ? jwt.getExpiresAt() : now.plus(FALLBACK_TOKEN_LIFE));
        messenger.send(session, "COMMAND_ACK", inbound.requestId(), Map.of());
    }

    // The token of an AUTH message, checked like any other token of the API (same issuer, audience and keys). Null when it is refused
    // (the client has been told and the socket closed), and never says why.
    private Jwt decode(ConnectionSession session, Inbound inbound) {
        JsonNode token = inbound.payload().path("accessToken");
        if (!token.isString() || token.stringValue().isBlank()) {
            authFailed(session, inbound.requestId());
            return null;
        }
        try {
            return jwtDecoder.decode(token.stringValue());
        } catch (JwtException e) {
            authFailed(session, inbound.requestId());
            return null;
        }
    }

    private static UUID userOf(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            return null;
        }
    }

    // No room data is given to a connection that did not authenticate: only the error, then the socket is closed.
    private void authFailed(ConnectionSession session, String requestId) {
        messenger.error(session, requestId, "AUTH_FAILED", "Authentication failed.", null);
        messenger.close(session, CloseStatus.POLICY_VIOLATION.withReason("Authentication failed"));
    }

    // ---- answering a failure ----

    private void reply(ConnectionSession session, String requestId, RuntimeException e) {
        reply(session, requestId, e, false);
    }

    // {@code mustClose}: the connection was taken out of the book and has no seat, so it is closed whatever the error.
    private void reply(ConnectionSession session, String requestId, RuntimeException e, boolean mustClose) {
        boolean closes = mustClose;
        String code;
        Long currentVersion = null;
        switch (e) {
            case BadMessageException bad -> code = "VALIDATION_ERROR";
            case HostOnlyException host -> code = "HOST_ONLY";
            case StalePlaybackVersionException stale -> {
                code = "STALE_PLAYBACK_VERSION";
                currentVersion = stale.getCurrentVersion();
            }
            case InvalidPlaybackCommandException invalid -> code = "VALIDATION_ERROR";
            case InvalidChatMessageException invalid -> code = "VALIDATION_ERROR";
            case InvalidSelectionException invalid -> code = "INVALID_SELECTION";
            case SelectionCheckUnavailableException unavailable -> code = "PROVIDER_UNAVAILABLE";
            // The member is no longer in the room, the room is over, or this connection was replaced: this socket has nothing left to do.
            case MembershipRequiredException gone -> {
                code = "MEMBERSHIP_REQUIRED";
                closes = true;
            }
            case RoomNotFoundException gone -> {
                code = "ROOM_NOT_FOUND";
                closes = true;
            }
            case RoomEndedException ended -> {
                code = "ROOM_ENDED";
                closes = true;
            }
            // The room was held by others for too long: the socket stays, and the client may send the command again.
            case RoomBusyException busy -> code = "SERVICE_UNAVAILABLE";
            case SessionReplacedException replaced -> {
                code = "SESSION_REPLACED";
                closes = true;
            }
            default -> {
                log.error("Unexpected failure on a room socket", e);
                code = "INTERNAL_ERROR";
            }
        }
        // The text of an unexpected failure is not given out.
        String message = "INTERNAL_ERROR".equals(code) ? "Something went wrong." : e.getMessage();
        messenger.error(session, requestId, code, message, currentVersion);
        if (closes) {
            messenger.close(session, CloseStatus.POLICY_VIOLATION);
        }
    }

    // ---- reading the messages ----

    // /ws/rooms/{roomId}: the last part of the path.
    private static UUID roomIdOf(URI uri) {
        if (uri == null || uri.getPath() == null) {
            return null;
        }
        String path = uri.getPath();
        try {
            return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static PlaybackCommand parseCommand(JsonNode payload) {
        JsonNode actionNode = payload.path("action");
        PlaybackCommand.Action action;
        try {
            action = PlaybackCommand.Action.valueOf(actionNode.isString() ? actionNode.stringValue() : "");
        } catch (IllegalArgumentException e) {
            throw new BadMessageException("action must be SELECT, PLAY, PAUSE or SEEK.");
        }
        JsonNode version = payload.path("expectedVersion");
        if (!version.isIntegralNumber()) {
            throw new BadMessageException("expectedVersion is required.");
        }
        MovieSelection selection = null;
        JsonNode selectionNode = payload.path("selection");
        if (!selectionNode.isMissingNode() && !selectionNode.isNull()) {
            String providerKey = textOf(selectionNode, "providerKey");
            String movieId = textOf(selectionNode, "movieId");
            if (!selectionNode.isObject() || providerKey == null || movieId == null) {
                throw new BadMessageException("selection needs providerKey and movieId.");
            }
            selection = new MovieSelection(providerKey, movieId, textOf(selectionNode, "episodeId"));
        }
        Long positionMs = null;
        JsonNode positionNode = payload.path("positionMs");
        if (!positionNode.isMissingNode() && !positionNode.isNull()) {
            if (!positionNode.isIntegralNumber()) {
                throw new BadMessageException("positionMs must be a whole number.");
            }
            positionMs = positionNode.longValue();
        }
        return new PlaybackCommand(action, version.longValue(), selection, positionMs);
    }

    private static String textOf(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() && !value.stringValue().isBlank() ? value.stringValue() : null;
    }

    /** A message that is not what the protocol expects. */
    static class BadMessageException extends RuntimeException {

        BadMessageException(String message) {
            super(message);
        }

    }

    /** A message from a client, read: its type, the request id it will be answered with, and its payload. */
    record Inbound(String type, String requestId, JsonNode payload) {

        static Inbound parse(JsonMapper json, String text, UUID roomId) {
            JsonNode root;
            try {
                root = json.readTree(text);
            } catch (RuntimeException e) {
                throw new BadMessageException("The message is not valid JSON.");
            }
            if (root == null || !root.isObject()) {
                throw new BadMessageException("The message must be a JSON object.");
            }
            JsonNode type = root.path("type");
            if (!type.isString() || type.stringValue().isBlank()) {
                throw new BadMessageException("type is required.");
            }
            JsonNode requestId = root.path("requestId");
            JsonNode room = root.path("roomId");
            if (room.isString() && !room.stringValue().equals(roomId.toString())) {
                throw new BadMessageException("roomId does not match this connection.");
            }
            return new Inbound(type.stringValue(), requestId.isString() ? requestId.stringValue() : null, root.path("payload"));
        }

    }

}
