package com.thanh.cinetogether.watchparty.ws;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * The book of the open connections, in memory (watch-party.md §3, "connections exist only in application memory"): by socket, by
 * connection id, and by room, so a room's members can be reached without looking at everyone else's. It is right for a single backend
 * instance; the database holds what must survive a restart (the membership and its {@code connection_id}).
 */
@Component
class RoomConnections {

    private final ConcurrentHashMap<String, ConnectionSession> bySocket = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConnectionSession> byConnection = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Set<ConnectionSession>> byRoom = new ConcurrentHashMap<>();

    boolean addPending(ConnectionSession session, int maxPending) {
        return addPending(session, maxPending, Integer.MAX_VALUE);
    }

    // A new socket that has not authenticated yet. Refused (false) when too many are already waiting for their AUTH, in all or from the same
    // address: one address cannot use up the places of everybody else.
    synchronized boolean addPending(ConnectionSession session, int maxPending, int maxPendingPerAddress) {
        long waiting = 0;
        long waitingFromThisAddress = 0;
        for (ConnectionSession candidate : bySocket.values()) {
            if (!candidate.authenticated()) {
                waiting++;
                if (candidate.remoteAddress().equals(session.remoteAddress())) {
                    waitingFromThisAddress++;
                }
            }
        }
        if (waiting >= maxPending || waitingFromThisAddress >= maxPendingPerAddress) {
            return false;
        }
        bySocket.put(session.socketId(), session);
        return true;
    }

    // From now on the session is a member's connection: it can be found by its connection id and reached through its room.
    void authenticated(ConnectionSession session, java.util.UUID userId, UUID connectionId, Instant tokenExpiresAt) {
        session.authenticate(userId, connectionId, tokenExpiresAt);
        byConnection.put(connectionId, session);
        byRoom.computeIfAbsent(session.roomId(), room -> ConcurrentHashMap.newKeySet()).add(session);
    }

    // The socket is gone: it is taken out of every index.
    void forget(ConnectionSession session) {
        bySocket.remove(session.socketId());
        if (session.connectionId() != null) {
            byConnection.remove(session.connectionId(), session);
        }
        byRoom.computeIfPresent(session.roomId(), (room, sessions) -> {
            sessions.remove(session);
            return sessions.isEmpty() ? null : sessions;
        });
    }

    Optional<ConnectionSession> bySocket(String socketId) {
        return Optional.ofNullable(bySocket.get(socketId));
    }

    Optional<ConnectionSession> byConnection(UUID connectionId) {
        return Optional.ofNullable(byConnection.get(connectionId));
    }

    // The authenticated connections to a room (a copy, so it can be walked while connections come and go).
    List<ConnectionSession> inRoom(UUID roomId) {
        Set<ConnectionSession> sessions = byRoom.get(roomId);
        return sessions == null ? List.of() : new ArrayList<>(sessions);
    }

    List<ConnectionSession> ofUser(UUID roomId, UUID userId) {
        return inRoom(roomId).stream().filter(session -> userId.equals(session.userId())).toList();
    }

    // Every open socket, waiting for its AUTH or not.
    List<ConnectionSession> all() {
        return new ArrayList<>(bySocket.values());
    }

}
