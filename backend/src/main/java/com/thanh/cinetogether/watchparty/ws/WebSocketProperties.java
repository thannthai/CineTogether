package com.thanh.cinetogether.watchparty.ws;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The limits of the room WebSocket (api.md §3.5), set under {@code app.websocket}. The values are a first guess to be tuned by testing
 * (watch-party.md §6.3, "exact thresholds will be determined through testing").
 *
 * @param maxMessageSize   the biggest message a client may send; a bigger one closes the connection
 * @param authTimeout      how long a new connection may stay without sending AUTH
 * @param maxPending       how many connections may wait for their AUTH at once, so unauthenticated sockets cannot pile up

 * @param maxPendingPerAddress how many of those may come from one client address, so one machine cannot use up the places of the others
 * @param pingInterval     how often the server pings an idle connection to see whether it is alive
 * @param idleTimeout      how long a connection may be silent (no message, no pong) before it is taken for dead
 * @param maxMessages      how many messages one connection may send in one {@code messageWindow}
 * @param messageWindow    the window of {@code maxMessages}
 * @param watchdogInterval how often the watchdog looks at all connections
 */
@ConfigurationProperties(prefix = "app.websocket")
public record WebSocketProperties(
        @DefaultValue("16KB") DataSize maxMessageSize,
        @DefaultValue("10s") Duration authTimeout,
        @DefaultValue("200") int maxPending,
        @DefaultValue("20") int maxPendingPerAddress,
        @DefaultValue("20s") Duration pingInterval,
        @DefaultValue("60s") Duration idleTimeout,
        @DefaultValue("60") int maxMessages,
        @DefaultValue("10s") Duration messageWindow,
        @DefaultValue("1s") Duration watchdogInterval) {
}
