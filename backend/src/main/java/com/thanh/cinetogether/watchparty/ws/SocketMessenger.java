package com.thanh.cinetogether.watchparty.ws;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.json.JsonMapper;

/** Writes the messages of api.md §3.2 to a connection, and closes connections. Sending never throws: a socket that fails is closed. */
@Component
class SocketMessenger {

    private static final Logger log = LoggerFactory.getLogger(SocketMessenger.class);

    // The envelope of every message from the server (api.md §3.2). Empty fields are left out.
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Outbound(String type, String requestId, UUID roomId, Instant occurredAt, Object payload) {
    }

    private final JsonMapper json;
    private final Clock clock;

    SocketMessenger(JsonMapper json, Clock clock) {
        this.json = json;
        this.clock = clock;
    }

    void send(ConnectionSession session, String type, String requestId, Object payload) {
        if (session.closing()) {
            return;
        }
        try {
            String text = json.writeValueAsString(new Outbound(type, requestId, session.roomId(), Instant.now(clock), payload));
            session.socket().sendMessage(new TextMessage(text));
        } catch (IOException | RuntimeException e) {
            // A socket that cannot take a message (gone, or too far behind) is of no use any more.
            log.debug("Could not send {} to a connection of room {}: {}", type, session.roomId(), e.toString());
            close(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    // A stable code, a readable message, and the request it answers (api.md §3.4, ERROR).
    void error(ConnectionSession session, String requestId, String code, String message, Long currentVersion) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        if (currentVersion != null) {
            payload.put("currentVersion", currentVersion);
        }
        send(session, "ERROR", requestId, payload);
    }

    void ping(ConnectionSession session) {
        try {
            session.socket().sendMessage(new PingMessage());
        } catch (IOException | RuntimeException e) {
            close(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    // After this nothing more is sent to the session; the container then reports the socket closed.
    void close(ConnectionSession session, CloseStatus status) {
        if (session.closing()) {
            return;
        }
        session.markClosing();
        try {
            session.socket().close(status);
        } catch (IOException | RuntimeException e) {
            log.debug("Could not close a connection of room {}: {}", session.roomId(), e.toString());
        }
    }

}
