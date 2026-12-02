package com.thanh.cinetogether.watchparty.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RoomMemberships extends JpaRepository<RoomMembership, UUID> {
}
