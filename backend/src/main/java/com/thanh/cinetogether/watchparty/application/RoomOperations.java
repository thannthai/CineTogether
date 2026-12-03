package com.thanh.cinetogether.watchparty.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.thanh.cinetogether.watchparty.domain.room.EndReason;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;
import com.thanh.cinetogether.watchparty.domain.room.RoomStatus;
import com.thanh.cinetogether.watchparty.persistence.WatchRoom;
import com.thanh.cinetogether.watchparty.persistence.WatchRooms;

/** The one way to change an existing room: a short transaction that locks the room row first (watch-party.md §7.4). */
@Service
public class RoomOperations {

    private final WatchRooms watchRooms;
    private final RoomPolicy policy;
    private final Clock clock;
    private final TransactionTemplate transaction;

    RoomOperations(WatchRooms watchRooms, RoomPolicy policy, Clock clock,
                   PlatformTransactionManager transactionManager) {
        this.watchRooms = watchRooms;
        this.policy = policy;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public <T> RoomOutcome<T> run(UUID roomId, RoomAction<T> action) {
        return transaction.execute(status -> runLocked(roomId, action));
    }

    // Runs inside the transaction. A refusal is returned, never thrown: an exception would roll the transaction back.
    private <T> RoomOutcome<T> runLocked(UUID roomId, RoomAction<T> action) {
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
            return new RoomOutcome.Ended<>(expired.get());
        }
        return new RoomOutcome.Done<>(action.apply(room, now));
    }

}
