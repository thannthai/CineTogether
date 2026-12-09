package com.thanh.cinetogether.watchparty.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.watchparty.application.PublicRoomPage;
import com.thanh.cinetogether.watchparty.application.PublicRoomSummary;
import com.thanh.cinetogether.watchparty.application.PublicRooms;
import com.thanh.cinetogether.watchparty.domain.room.PublicRoomPaging;

// Open to anybody, with no token (SecurityConfig), and read only. What the answers may hold is decided in PublicRooms.
@RestController
@RequestMapping("/api/v1/public-rooms")
class PublicRoomsController {

    private final PublicRooms publicRooms;

    PublicRoomsController(PublicRooms publicRooms) {
        this.publicRooms = publicRooms;
    }

    @GetMapping
    PublicRoomPage list(@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return publicRooms.list(PublicRoomPaging.of(page, size));
    }

    @GetMapping("/{roomId}")
    PublicRoomSummary preview(@PathVariable UUID roomId) {
        return publicRooms.preview(roomId);
    }

}
