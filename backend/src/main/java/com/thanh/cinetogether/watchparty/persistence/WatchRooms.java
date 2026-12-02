package com.thanh.cinetogether.watchparty.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface WatchRooms extends JpaRepository<WatchRoom, UUID> {

    // The room row with a write lock (SELECT ... FOR UPDATE), held until the transaction ends (watch-party.md §7.4).
    // It must run inside a transaction.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from WatchRoom r where r.id = :id")
    Optional<WatchRoom> findByIdForUpdate(@Param("id") UUID id);

}
