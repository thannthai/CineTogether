package com.thanh.cinetogether.watchparty.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.thanh.cinetogether.watchparty.application.MediaAccess;
import com.thanh.cinetogether.watchparty.application.MediaProvider;
import com.thanh.cinetogether.watchparty.application.RoomEvent;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;

// Who is taken out of the call, and when: a person who left or was removed, and everybody when the room ends; nothing else.
class MediaCleanupTests {

    private final List<String> calls = new ArrayList<>();

    private final MediaProvider provider = new MediaProvider() {
        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public MediaAccess accessFor(UUID roomId, UUID userId, String displayName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void removeParticipant(UUID roomId, UUID userId) {
            calls.add("remove " + roomId + " " + userId);
        }

        @Override
        public void closeRoom(UUID roomId) {
            calls.add("close " + roomId);
        }
    };

    // Runs the work in the calling thread, so the test needs no waiting.
    private static final class DirectExecutor extends AbstractExecutorService {
        @Override public void execute(Runnable command) { command.run(); }
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
    }

    private final MediaCleanup cleanup = new MediaCleanup(provider, new DirectExecutor());
    private final UUID room = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();

    @Test
    void aRemovedMemberIsTakenOutOfTheCall() {
        cleanup.on(new RoomEvent.MemberRemoved(room, user, RoomEvent.Departure.KICKED));

        assertThat(calls).containsExactly("remove " + room + " " + user);
    }

    @Test
    void aMemberWhoLeftIsTakenOutOfTheCall() {
        cleanup.on(new RoomEvent.MemberRemoved(room, user, RoomEvent.Departure.LEFT));

        assertThat(calls).containsExactly("remove " + room + " " + user);
    }

    // A reservation that ran out: the person is no longer in the room, so they must not stay in its call.
    @Test
    void aMemberWhoseReservationRanOutIsTakenOutOfTheCall() {
        cleanup.on(new RoomEvent.MemberExpired(room, user));

        assertThat(calls).containsExactly("remove " + room + " " + user);
    }

    @Test
    void aRoomThatEndedHasItsCallClosed() {
        cleanup.on(new RoomEvent.RoomEnded(room, EndReason.HOST_ENDED));

        assertThat(calls).containsExactly("close " + room);
    }
}
