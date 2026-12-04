package com.thanh.cinetogether.watchparty.persistence;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.RoomStatus;
import com.thanh.cinetogether.watchparty.domain.room.Visibility;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "watch_rooms")
public class WatchRoom {

    @Id
    private UUID id;

    @Column(name = "invite_code", nullable = false, length = 64)
    private String inviteCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 7)
    private Visibility visibility;

    // Null only while the room awaits a Host.
    @Column(name = "host_user_id")
    private UUID hostUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RoomStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    // Null while somebody is connected.
    @Column(name = "empty_since")
    private Instant emptySince;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 24)
    private EndReason endReason;

    protected WatchRoom() {
    }

    // A new room: ACTIVE, with the Host recorded and nobody connected yet.
    public static WatchRoom create(UUID id, String inviteCode, Visibility visibility, UUID hostUserId, Instant now,
                                   RoomPolicy policy) {
        WatchRoom room = new WatchRoom();
        room.id = id;
        room.inviteCode = inviteCode;
        room.visibility = visibility;
        room.hostUserId = hostUserId;
        room.status = RoomStatus.ACTIVE;
        room.createdAt = now;
        room.expiresAt = policy.expiresAt(now);
        // Nobody is connected yet, so the empty-room clock starts now.
        room.emptySince = now;
        return room;
    }

    public UUID getId() {
        return id;
    }

    // Null while the room awaits a Host.
    public String getInviteCode() {
        return inviteCode;
    }

    public Visibility getVisibility() {
        return visibility;
    }

    public UUID getHostUserId() {
        return hostUserId;
    }

    public RoomStatus getStatus() {
        return status;
    }

    // Set only once the room has ended.
    public EndReason getEndReason() {
        return endReason;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    // Null while somebody is connected.
    public Instant getEmptySince() {
        return emptySince;
    }

    // Null while somebody is connected; otherwise the moment the room became empty.
    public void changeEmptySince(Instant emptySince) {
        this.emptySince = emptySince;
    }

    // A new Host, or null when nobody can take over and the room awaits one.
    public void changeHost(UUID newHostUserId) {
        this.hostUserId = newHostUserId;
    }

    // The room is over for good. Hibernate saves the change when the transaction commits.
    public void end(EndReason reason, Instant now) {
        this.status = RoomStatus.ENDED;
        this.endedAt = now;
        this.endReason = reason;
    }

}
