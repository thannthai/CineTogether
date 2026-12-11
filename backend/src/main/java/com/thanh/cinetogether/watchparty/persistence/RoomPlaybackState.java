package com.thanh.cinetogether.watchparty.persistence;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.playback.MovieSelection;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackState;
import com.thanh.cinetogether.watchparty.domain.playback.PlaybackStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// The authoritative shared playback of a room: one row per room, its id is the room's id.
@Entity
@Table(name = "room_playback_states")
public class RoomPlaybackState {

    @Id
    @Column(name = "room_id")
    private UUID roomId;

    // The three selection columns are all null while no movie is chosen.
    @Column(name = "provider_key", length = 50)
    private String providerKey;

    @Column(name = "movie_external_id")
    private String movieExternalId;

    @Column(name = "episode_external_id")
    private String episodeExternalId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PlaybackStatus status;

    // The position at referenceAt; while PLAYING the expected position moves on from there.
    @Column(name = "position_ms", nullable = false)
    private long positionMs;

    @Column(name = "reference_at", nullable = false)
    private Instant referenceAt;

    // Raised by one on every accepted change, so clients can ignore older updates. Not a JPA @Version: the room lock
    // already serialises writers.
    @Column(nullable = false)
    private long version;

    protected RoomPlaybackState() {
    }

    // A new room starts paused at zero, with the movie the creator chose, if any.
    public static RoomPlaybackState initial(UUID roomId, Instant now, MovieSelection selection) {
        RoomPlaybackState state = new RoomPlaybackState();
        state.roomId = roomId;
        if (selection != null) {
            state.providerKey = selection.providerKey();
            state.movieExternalId = selection.movieId();
            state.episodeExternalId = selection.episodeId();
        }
        state.status = PlaybackStatus.PAUSED;
        state.positionMs = 0;
        state.referenceAt = now;
        state.version = 0;
        return state;
    }

    // The chosen movie, or null while none is chosen.
    public MovieSelection selection() {
        return movieExternalId == null ? null : new MovieSelection(providerKey, movieExternalId, episodeExternalId);
    }

    public PlaybackStatus getStatus() {
        return status;
    }

    public long getPositionMs() {
        return positionMs;
    }

    public Instant getReferenceAt() {
        return referenceAt;
    }

    public long getVersion() {
        return version;
    }

    // The playback as the rules see it.
    public PlaybackState toState() {
        return new PlaybackState(selection(), status, positionMs, referenceAt, version);
    }

    // Saves what the rules decided. Hibernate writes it with the transaction.
    public void update(PlaybackState next) {
        MovieSelection selection = next.selection();
        this.providerKey = selection == null ? null : selection.providerKey();
        this.movieExternalId = selection == null ? null : selection.movieId();
        this.episodeExternalId = selection == null ? null : selection.episodeId();
        this.status = next.status();
        this.positionMs = next.positionMs();
        this.referenceAt = next.referenceAt();
        this.version = next.version();
    }

    public UUID getRoomId() {
        return roomId;
    }

}
