package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.util.unit.DataSize;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

// The watchdog (api.md §3.5): a connection that does not authenticate, whose token ran out, or that went silent, is closed; the others are
// pinged. The time is a parameter of sweep(), so each deadline is walked through without waiting. Sockets are mocks.
class ConnectionWatchdogTests {

    private static final Instant T0 = Instant.parse("2026-12-11T10:00:00Z");

    // 10 s to authenticate, a ping every 20 s, silent for more than 60 s is taken for dead.
    private final WebSocketProperties properties = new WebSocketProperties(DataSize.ofKilobytes(16), Duration.ofSeconds(10), 200, 200,
            Duration.ofSeconds(20), Duration.ofSeconds(60), 60, Duration.ofSeconds(10), Duration.ofSeconds(1));
    private final RoomConnections connections = new RoomConnections();
    private final SocketMessenger messenger = new SocketMessenger(JsonMapper.builder().build(), Clock.fixed(T0, ZoneOffset.UTC));
    private final ConnectionWatchdog watchdog = new ConnectionWatchdog(connections, messenger, properties, Clock.fixed(T0, ZoneOffset.UTC));

    private WebSocketSession socket(String id) {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn(id);
        return socket;
    }

    private ConnectionSession pending(WebSocketSession socket) {
        ConnectionSession session = new ConnectionSession(socket, UUID.randomUUID(), T0);
        connections.addPending(session, 200);
        return session;
    }

    private ConnectionSession authenticated(WebSocketSession socket, Instant tokenExpiresAt) {
        ConnectionSession session = pending(socket);
        connections.authenticated(session, UUID.randomUUID(), UUID.randomUUID(), tokenExpiresAt);
        return session;
    }

    private CloseStatus closeStatusOf(WebSocketSession socket) throws IOException {
        ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
        verify(socket).close(status.capture());
        return status.getValue();
    }

    private String lastTextSentTo(WebSocketSession socket) throws IOException {
        ArgumentCaptor<TextMessage> message = ArgumentCaptor.forClass(TextMessage.class);
        verify(socket).sendMessage(message.capture());
        return message.getValue().getPayload();
    }

    // ---- a connection that never authenticates ----

    @Test
    void aConnectionStillWithinTheAuthDeadlineIsLeftAlone() throws Exception {
        WebSocketSession socket = socket("s1");
        pending(socket);

        watchdog.sweep(T0.plusSeconds(9));

        verify(socket, never()).close(any(CloseStatus.class));
    }

    @Test
    void aConnectionThatDidNotAuthenticateInTimeIsToldAndClosed() throws Exception {
        WebSocketSession socket = socket("s1");
        pending(socket);

        watchdog.sweep(T0.plusSeconds(10));

        assertThat(lastTextSentTo(socket)).contains("AUTH_FAILED");
        assertThat(closeStatusOf(socket).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    // ---- the token ----

    @Test
    void aTokenThatHasNotRunOutIsLeftAlone() throws Exception {
        WebSocketSession socket = socket("s1");
        authenticated(socket, T0.plusSeconds(60));

        watchdog.sweep(T0.plusSeconds(59));

        verify(socket, never()).close(any(CloseStatus.class));
    }

    @Test
    void aTokenThatRanOutClosesTheConnection() throws Exception {
        WebSocketSession socket = socket("s1");
        authenticated(socket, T0.plusSeconds(60));

        watchdog.sweep(T0.plusSeconds(60));

        assertThat(lastTextSentTo(socket)).contains("TOKEN_EXPIRED");
        assertThat(closeStatusOf(socket).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    // ---- a connection that went silent ----

    @Test
    void aConnectionSilentForExactlyTheIdleTimeoutIsStillAlive() throws Exception {
        WebSocketSession socket = socket("s1");
        authenticated(socket, T0.plus(Duration.ofHours(1)));

        watchdog.sweep(T0.plusSeconds(60));

        verify(socket, never()).close(any(CloseStatus.class));
    }

    @Test
    void aConnectionSilentForLongerThanTheIdleTimeoutIsTakenForDead() throws Exception {
        WebSocketSession socket = socket("s1");
        authenticated(socket, T0.plus(Duration.ofHours(1)));

        watchdog.sweep(T0.plusSeconds(61));

        assertThat(closeStatusOf(socket).getCode()).isEqualTo(CloseStatus.SESSION_NOT_RELIABLE.getCode());
    }

    // A pong, or any message, shows the connection is alive: the silence counts from then.
    @Test
    void signsOfLifeStartTheSilenceAgain() throws Exception {
        WebSocketSession socket = socket("s1");
        ConnectionSession session = authenticated(socket, T0.plus(Duration.ofHours(1)));
        session.seen(T0.plusSeconds(50));

        watchdog.sweep(T0.plusSeconds(100));

        verify(socket, never()).close(any(CloseStatus.class));
    }

    // ---- the ping ----

    @Test
    void aConnectionIsPingedOnceItsTurnComesAndNotBeforeAgain() throws Exception {
        WebSocketSession socket = socket("s1");
        ConnectionSession session = authenticated(socket, T0.plus(Duration.ofHours(1)));
        session.seen(T0.plusSeconds(25));

        watchdog.sweep(T0.plusSeconds(19));
        verify(socket, never()).sendMessage(any(PingMessage.class));

        watchdog.sweep(T0.plusSeconds(20));
        verify(socket, times(1)).sendMessage(any(PingMessage.class));

        watchdog.sweep(T0.plusSeconds(30));
        verify(socket, times(1)).sendMessage(any(PingMessage.class));

        session.seen(T0.plusSeconds(45));
        watchdog.sweep(T0.plusSeconds(40));
        verify(socket, times(2)).sendMessage(any(PingMessage.class));
    }

    // A socket that cannot even take a ping is no use any more.
    @Test
    void aSocketThatCannotTakeAPingIsClosed() throws Exception {
        WebSocketSession socket = socket("s1");
        authenticated(socket, T0.plus(Duration.ofHours(1)));
        doThrow(new IOException("broken pipe")).when(socket).sendMessage(any(PingMessage.class));

        watchdog.sweep(T0.plusSeconds(20));

        assertThat(closeStatusOf(socket).getCode()).isEqualTo(CloseStatus.SESSION_NOT_RELIABLE.getCode());
    }

    // ---- sockets already being closed ----

    @Test
    void aConnectionAlreadyBeingClosedIsNotLookedAtAgain() throws Exception {
        WebSocketSession socket = socket("s1");
        ConnectionSession session = pending(socket);
        messenger.close(session, CloseStatus.NORMAL);

        watchdog.sweep(T0.plusSeconds(100));

        verify(socket, times(1)).close(any(CloseStatus.class));
    }

    // One socket that misbehaves does not stop the watchdog from looking at the others.
    @Test
    void oneBrokenSocketDoesNotStopTheSweep() throws Exception {
        WebSocketSession broken = socket("s1");
        doThrow(new IOException("boom")).when(broken).close(any(CloseStatus.class));
        pending(broken);
        WebSocketSession fine = socket("s2");
        pending(fine);

        watchdog.sweep(T0.plusSeconds(11));

        verify(fine).close(any(CloseStatus.class));
    }

}
