package com.thanh.cinetogether.watchparty.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoomChatMessages extends JpaRepository<RoomChatMessage, Long> {

    // The newest messages of one room, newest first; the id settles messages of the same instant. It uses the index
    // (room_id, created_at DESC, id DESC) of database.md §4.2.
    List<RoomChatMessage> findByRoomIdOrderByCreatedAtDescIdDesc(UUID roomId, Limit limit);

}
