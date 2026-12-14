package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManager;

import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.membership.RoomNormalization;
import com.thanh.cinetogether.watchparty.domain.room.EmptyRoomClock;
import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.RoomBusyException;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.RoomStatus;
import com.thanh.cinetogether.watchparty.persistence.RoomMembership;
import com.thanh.cinetogether.watchparty.persistence.RoomMemberships;
import com.thanh.cinetogether.watchparty.persistence.WatchRoom;
import com.thanh.cinetogether.watchparty.persistence.WatchRooms;

/** The one way to change an existing room: a short transaction that locks the room row first (watch-party.md §7.4). */
@Service
public class RoomOperations {

    private final WatchRooms watchRooms;
    private final RoomMemberships memberships;
    private final RoomPolicy policy;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final EntityManager entityManager;
    private final String lockTimeout;

    RoomOperations(WatchRooms watchRooms, RoomMemberships memberships, RoomPolicy policy, Clock clock,
                   ApplicationEventPublisher events, PlatformTransactionManager transactionManager, EntityManager entityManager,
                   @Value("${app.watch-party.lock-timeout:2s}") Duration lockTimeout) {
        this.watchRooms = watchRooms;
        this.memberships = memberships;
        this.policy = policy;
        this.clock = clock;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
        this.entityManager = entityManager;
        this.lockTimeout = lockTimeout.toMillis() + "ms";
    }

    public <T> RoomOutcome<T> run(UUID roomId, RoomAction<T> action) {
        // What the frame itself found out (a reservation that ran out, a new Host, a room that ended on its deadline) is told to the
        // people connected only once the transaction has committed: if it rolls back, nothing happened and nothing is told.
        List<RoomEvent> happened = new ArrayList<>();
        RoomOutcome<T> outcome;
        try {
            outcome = transaction.execute(status -> runLocked(roomId, action, happened));
        } catch (PessimisticLockingFailureException e) {
            // The row stayed locked past the limit: the caller gives up instead of holding one of the few database connections for long.
            throw new RoomBusyException();
        }
        happened.forEach(events::publishEvent);
        return outcome;
    }

    // Runs inside the transaction. A refusal is returned, never thrown: an exception would roll the transaction back.
    private <T> RoomOutcome<T> runLocked(UUID roomId, RoomAction<T> action, List<RoomEvent> happened) {
        // Waiting for the room's row is limited (for this transaction only), so one busy room cannot hold the whole small pool of connections.
        entityManager.createNativeQuery("select set_config('lock_timeout', :limit, true)").setParameter("limit", lockTimeout).getSingleResult();
        Optional<WatchRoom> locked = watchRooms.findByIdForUpdate(roomId);
        if (locked.isEmpty()) {
            return new RoomOutcome.NotFound<>();
        }
        WatchRoom room = locked.get();
        if (room.getStatus() == RoomStatus.ENDED) {
            return new RoomOutcome.Ended<>(room.getEndReason());
        }
        Instant now = Instant.now(clock);
        // Lazy expiry: even if no cleanup has run, a room past a deadline ends now. The ending is saved with the
        // transaction because the refusal below is a value, not an exception.
        Optional<EndReason> expired = policy.expiredReason(room.getExpiresAt(), room.getEmptySince(), now);
        if (expired.isPresent()) {
            room.end(expired.get(), now);
            happened.add(new RoomEvent.RoomEnded(roomId, expired.get()));
            return new RoomOutcome.Ended<>(expired.get());
        }
        normalize(room, now, happened);
        T result = action.apply(room, now);
        updateEmptyClock(room, now);
        return new RoomOutcome.Done<>(result);
    }

    // After the action, judged on what it did: the empty-room clock runs while nobody is connected (watch-party.md §7.4, step 3).
    private void updateEmptyClock(WatchRoom room, Instant now) {
        boolean someoneConnected = memberships.findByRoomId(room.getId()).stream()
                .anyMatch(member -> member.getStatus() == MembershipStatus.CONNECTED);
        room.changeEmptySince(EmptyRoomClock.next(room.getEmptySince(), someoneConnected, now));
    }

    // Brings the room up to date with the clock before anything is decided on it (watch-party.md §7.4, step 2): reservations
    // that ran out are released and a Host who lost the room is replaced. Hibernate saves the changes with the transaction.
    private void normalize(WatchRoom room, Instant now, List<RoomEvent> happened) {
        List<RoomMembership> members = memberships.findByRoomId(room.getId());
        RoomNormalization normalization = RoomNormalization.of(room.getHostUserId(),
                members.stream().map(RoomMembership::toState).toList(), now);
        for (RoomMembership member : members) {
            if (normalization.expiredMembershipIds().contains(member.getId())) {
                member.expire(now);
                happened.add(new RoomEvent.MemberExpired(room.getId(), member.getUserId()));
            }
        }
        if (!normalization.expiredMembershipIds().isEmpty()) {
            happened.add(new RoomEvent.RoomChanged(room.getId(), RoomEvent.Reason.MEMBER_EXPIRED));
        }
        if (normalization.hostChanged()) {
            room.changeHost(normalization.hostUserId());
            happened.add(new RoomEvent.RoomChanged(room.getId(), RoomEvent.Reason.HOST_CHANGED));
        }
    }

}
