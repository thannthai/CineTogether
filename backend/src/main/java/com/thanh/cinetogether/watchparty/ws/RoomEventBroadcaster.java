package com.thanh.cinetogether.watchparty.ws;

import java.util.Map;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

import com.thanh.cinetogether.watchparty.application.RoomEvent;

/**
 * Tells the people connected to a room what happened to it. It listens to the events the application publishes after a transaction has
 * committed (watch-party.md §7.4), so nobody is told something that was rolled back. Delivery is best effort (api.md §3.5): a client
 * that misses a message recovers with a snapshot. A failure here never reaches the operation that caused the event.
 */
@Component
class RoomEventBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(RoomEventBroadcaster.class);

    private final RoomConnections connections;
    private final SocketMessenger messenger;

    RoomEventBroadcaster(RoomConnections connections, SocketMessenger messenger) {
        this.connections = connections;
        this.messenger = messenger;
    }

    // Members or the Host changed: the clients read the snapshot again. The connection that caused it is not told about itself.
    @EventListener
    void on(RoomEvent.RoomChanged event) {
        safely(event, () -> connections.inRoom(event.roomId()).stream()
                .filter(session -> !session.connectionId().equals(event.exceptConnectionId()))
                .forEach(session -> messenger.send(session, "ROOM_CHANGED", null, Map.of("reason", event.reason().name()))));
    }

    @EventListener
    void on(RoomEvent.PlaybackUpdated event) {
        safely(event, () -> connections.inRoom(event.roomId())
                .forEach(session -> messenger.send(session, "PLAYBACK_UPDATED", null, event.state())));
    }

    // A chat message was stored: everyone connected to the room reads it, the sender too (the sender's own list is filled by this).
    @EventListener
    void on(RoomEvent.ChatPosted event) {
        safely(event, () -> connections.inRoom(event.roomId())
                .forEach(session -> messenger.send(session, "CHAT_MESSAGE", null, event.message())));
    }

    // The room is over: everyone is told why, and every connection to it is closed.
    @EventListener
    void on(RoomEvent.RoomEnded event) {
        safely(event, () -> connections.inRoom(event.roomId()).forEach(session -> {
            messenger.send(session, "ROOM_ENDED", null, Map.of("reason", event.reason().name()));
            messenger.close(session, CloseStatus.NORMAL.withReason("Room ended"));
        }));
    }

    // A member who left or was removed has nothing to do in the room any more: a removed one is told, and every connection of theirs to
    // the room is closed.
    @EventListener
    void on(RoomEvent.MemberRemoved event) {
        safely(event, () -> connections.ofUser(event.roomId(), event.userId()).forEach(session -> {
            if (event.departure() == RoomEvent.Departure.KICKED) {
                messenger.send(session, "MEMBER_KICKED", null, Map.of());
                messenger.close(session, CloseStatus.POLICY_VIOLATION.withReason("Removed from the room"));
            } else {
                messenger.close(session, CloseStatus.NORMAL.withReason("Left the room"));
            }
        }));
    }

    private void safely(RoomEvent event, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.warn("Could not announce {}", event, e);
        }
    }

}
