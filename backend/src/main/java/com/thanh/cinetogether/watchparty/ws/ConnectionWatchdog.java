package com.thanh.cinetogether.watchparty.ws;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

/**
 * Looks at every open connection now and then (api.md §3.5): one that never authenticated is closed after the AUTH deadline; one whose
 * token ran out without a renewing AUTH is closed; one that has been silent for too long is taken for dead; the others are pinged, so a
 * dead connection is noticed (a browser answers a ping with a pong by itself). A closed connection then goes through the normal close:
 * the member keeps the slot for the grace period.
 */
@Component
class ConnectionWatchdog {

    private static final Logger log = LoggerFactory.getLogger(ConnectionWatchdog.class);

    private final RoomConnections connections;
    private final SocketMessenger messenger;
    private final WebSocketProperties properties;
    private final Clock clock;

    ConnectionWatchdog(RoomConnections connections, SocketMessenger messenger, WebSocketProperties properties, Clock clock) {
        this.connections = connections;
        this.messenger = messenger;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.websocket.watchdog-interval:1s}")
    void sweep() {
        sweep(Instant.now(clock));
    }

    // The time is a parameter, so a test can walk through the deadlines without waiting.
    void sweep(Instant now) {
        for (ConnectionSession session : connections.all()) {
            try {
                look(session, now);
            } catch (RuntimeException e) {
                log.warn("The watchdog could not look at a connection of room {}", session.roomId(), e);
            }
        }
    }

    private void look(ConnectionSession session, Instant now) {
        if (session.closing()) {
            return;
        }
        if (!session.authenticated()) {
            if (!now.isBefore(session.openedAt().plus(properties.authTimeout()))) {
                messenger.error(session, null, "AUTH_FAILED", "AUTH was not received in time.", null);
                messenger.close(session, CloseStatus.POLICY_VIOLATION.withReason("AUTH not received in time"));
            }
            return;
        }
        if (!now.isBefore(session.tokenExpiresAt())) {
            messenger.error(session, null, "TOKEN_EXPIRED", "The access token has expired. Send AUTH with a new one.", null);
            messenger.close(session, CloseStatus.POLICY_VIOLATION.withReason("Token expired"));
            return;
        }
        if (Duration.between(session.lastSeen(), now).compareTo(properties.idleTimeout()) > 0) {
            messenger.close(session, CloseStatus.SESSION_NOT_RELIABLE.withReason("No sign of life"));
            return;
        }
        if (Duration.between(session.lastPingAt(), now).compareTo(properties.pingInterval()) >= 0) {
            session.pinged(now);
            messenger.ping(session);
        }
    }

}
