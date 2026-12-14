package com.thanh.cinetogether.watchparty.infrastructure;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.thanh.cinetogether.watchparty.application.MediaProvider;
import com.thanh.cinetogether.watchparty.application.RoomEvent;

import jakarta.annotation.PreDestroy;

/**
 * Keeps the call of a room in step with the room: a person who left or was removed is taken out of it, and a room that ended has its call
 * closed. It listens to the events published after the commit, and talks to the media server on its own thread so a slow server never makes a
 * kick or the end of a room wait.
 */
@Component
class MediaCleanup {

    private final MediaProvider media;
    private final ExecutorService worker;

    @Autowired
    MediaCleanup(MediaProvider media) {
        this(media, Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "media-cleanup");
            thread.setDaemon(true);
            return thread;
        }));
    }

    // For tests, which pass an executor that runs the work at once.
    MediaCleanup(MediaProvider media, ExecutorService worker) {
        this.media = media;
        this.worker = worker;
    }

    @EventListener
    void on(RoomEvent.MemberRemoved event) {
        worker.execute(() -> media.removeParticipant(event.roomId(), event.userId()));
    }

    // A seat that ran out: whoever still sits in the call without it is sent out.
    @EventListener
    void on(RoomEvent.MemberExpired event) {
        worker.execute(() -> media.removeParticipant(event.roomId(), event.userId()));
    }

    @EventListener
    void on(RoomEvent.RoomEnded event) {
        worker.execute(() -> media.closeRoom(event.roomId()));
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }

}
