package com.thanh.cinetogether.watchparty.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface WatchRooms extends JpaRepository<WatchRoom, UUID> {

    // Looks a room up by its invitation code, without a lock: the code is not the key, so the room has to be found
    // before it can be locked by its id (database.md §5.1).
    Optional<WatchRoom> findByInviteCode(String inviteCode);

    // The room row with a write lock (SELECT ... FOR UPDATE), held until the transaction ends (watch-party.md §7.4).
    // It must run inside a transaction.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from WatchRoom r where r.id = :id")
    Optional<WatchRoom> findByIdForUpdate(@Param("id") UUID id);

}
