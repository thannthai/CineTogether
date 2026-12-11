package com.thanh.cinetogether.watchparty.persistence;

import java.time.Instant;
import java.util.UUID;

import com.thanh.cinetogether.watchparty.domain.membership.MemberState;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "room_memberships")
public class RoomMembership {

    @Id
    private UUID id;

    @Column(name = "room_id", nullable = false)
    private UUID roomId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MembershipStatus status;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "status_changed_at", nullable = false)
    private Instant statusChangedAt;

    // Set only while CONNECTED: identifies the one connection allowed to act for this member.
    @Column(name = "connection_id")
    private UUID connectionId;

    // Set only while DISCONNECTED: the reserved slot lasts until this moment.
    @Column(name = "reconnect_deadline_at")
    private Instant reconnectDeadlineAt;

    protected RoomMembership() {
    }

    // A slot reserved for a user who created or joined the room but has not connected yet.
    public static RoomMembership reserve(UUID id, UUID roomId, UUID userId, Instant now, RoomPolicy policy) {
        RoomMembership membership = new RoomMembership();
        membership.id = id;
        membership.roomId = roomId;
        membership.userId = userId;
        membership.status = MembershipStatus.DISCONNECTED;
        membership.joinedAt = now;
        membership.statusChangedAt = now;
        membership.reconnectDeadlineAt = policy.reconnectDeadline(now);
        return membership;
    }

    public UUID getId() {
        return id;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    // The member as the domain rules see it.
    public MemberState toState() {
        return new MemberState(id, userId, status, joinedAt, reconnectDeadlineAt);
    }

    // A member who had left, was removed or ran out comes back by joining again: the same row, a fresh reservation.
    public void rejoin(Instant now, RoomPolicy policy) {
        this.status = MembershipStatus.DISCONNECTED;
        this.joinedAt = now;
        this.statusChangedAt = now;
        this.connectionId = null;
        this.reconnectDeadlineAt = policy.reconnectDeadline(now);
    }

    // The member gave up the seat. The schema allows a LEFT member neither a connection nor a deadline.
    public void leave(Instant now) {
        this.status = MembershipStatus.LEFT;
        this.statusChangedAt = now;
        this.connectionId = null;
        this.reconnectDeadlineAt = null;
    }

    // The Host removed the member: the slot is released and the old connection and reservation are no longer valid. The schema
    // allows a REMOVED member neither a connection nor a deadline. Removal is not a ban: the member may Join again.
    public void remove(Instant now) {
        this.status = MembershipStatus.REMOVED;
        this.statusChangedAt = now;
        this.connectionId = null;
        this.reconnectDeadlineAt = null;
    }

    // A WebSocket connection was attached (docs/design/watch-party.md §4.1): the member is connected through this connection, and only
    // this one may act for them. The reservation is no longer needed.
    public void attach(UUID newConnectionId, Instant now) {
        this.status = MembershipStatus.CONNECTED;
        this.statusChangedAt = now;
        this.connectionId = newConnectionId;
        this.reconnectDeadlineAt = null;
    }

    // The connection was lost (watch-party.md §4.2): the slot stays reserved for the grace period, so the member can come back.
    public void detach(Instant now, RoomPolicy policy) {
        this.status = MembershipStatus.DISCONNECTED;
        this.statusChangedAt = now;
        this.connectionId = null;
        this.reconnectDeadlineAt = policy.reconnectDeadline(now);
    }

    public UUID getUserId() {
        return userId;
    }

    // The one connection allowed to act for the member, or null while they are not connected.
    public UUID getConnectionId() {
        return connectionId;
    }

    // The reservation ran out: the slot is released. The schema allows an EXPIRED member neither a connection nor a deadline.
    public void expire(Instant now) {
        this.status = MembershipStatus.EXPIRED;
        this.statusChangedAt = now;
        this.connectionId = null;
        this.reconnectDeadlineAt = null;
    }

}
