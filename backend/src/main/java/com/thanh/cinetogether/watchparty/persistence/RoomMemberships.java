package com.thanh.cinetogether.watchparty.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RoomMemberships extends JpaRepository<RoomMembership, UUID> {

    // Every member row of the room, whatever its status.
    List<RoomMembership> findByRoomId(UUID roomId);

}
