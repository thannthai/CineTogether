package com.thanh.cinetogether.watchparty.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WatchRooms extends JpaRepository<WatchRoom, UUID> {
}
