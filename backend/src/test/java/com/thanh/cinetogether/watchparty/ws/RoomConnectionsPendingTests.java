package com.thanh.cinetogether.watchparty.ws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

// The sockets that wait for their AUTH are limited in all and per client address, so one address cannot use up the room for everybody else.
class RoomConnectionsPendingTests {

    private static final Instant T0 = Instant.parse("2026-12-14T10:00:00Z");

    private final RoomConnections connections = new RoomConnections();
    private int next = 0;

    private ConnectionSession socketFrom(String address) throws Exception {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("socket-" + next++);
        when(socket.getRemoteAddress()).thenReturn(address == null ? null : new InetSocketAddress(InetAddress.getByName(address), 40_000 + next));
        return new ConnectionSession(socket, UUID.randomUUID(), T0);
    }

    @Test
    void anAddressMayHaveOnlyAFewSocketsWaitingAndTheNextIsRefused() throws Exception {
        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 2)).isTrue();
        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 2)).isTrue();

        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 2)).isFalse();
    }

    @Test
    void anotherAddressIsNotAffected() throws Exception {
        connections.addPending(socketFrom("203.0.113.5"), 100, 1);
        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 1)).isFalse();

        assertThat(connections.addPending(socketFrom("203.0.113.6"), 100, 1)).isTrue();
    }

    @Test
    void theLimitInAllStillApplies() throws Exception {
        assertThat(connections.addPending(socketFrom("203.0.113.5"), 2, 10)).isTrue();
        assertThat(connections.addPending(socketFrom("203.0.113.6"), 2, 10)).isTrue();

        assertThat(connections.addPending(socketFrom("203.0.113.7"), 2, 10)).isFalse();
    }

    // A socket that has authenticated is a member's connection, not a waiting one: it frees its place for the next.
    @Test
    void aSocketThatAuthenticatedNoLongerCounts() throws Exception {
        ConnectionSession first = socketFrom("203.0.113.5");
        connections.addPending(first, 100, 1);
        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 1)).isFalse();

        connections.authenticated(first, UUID.randomUUID(), UUID.randomUUID(), T0.plusSeconds(3600));

        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 1)).isTrue();
    }

    @Test
    void aSocketThatClosedFreesItsPlace() throws Exception {
        ConnectionSession first = socketFrom("203.0.113.5");
        connections.addPending(first, 100, 1);

        connections.forget(first);

        assertThat(connections.addPending(socketFrom("203.0.113.5"), 100, 1)).isTrue();
    }

    // When the address is not known (it should always be) the sockets share one place rather than escaping the limit.
    @Test
    void socketsWhoseAddressIsUnknownShareOnePlace() throws Exception {
        assertThat(connections.addPending(socketFrom(null), 100, 1)).isTrue();

        assertThat(connections.addPending(socketFrom(null), 100, 1)).isFalse();
    }

}
