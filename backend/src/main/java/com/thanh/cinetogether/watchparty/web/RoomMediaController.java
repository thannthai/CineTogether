package com.thanh.cinetogether.watchparty.web;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.watchparty.application.MediaAccess;
import com.thanh.cinetogether.watchparty.application.RoomMedia;

@RestController
@RequestMapping("/api/v1/rooms")
class RoomMediaController {

    private final RoomMedia roomMedia;

    RoomMediaController(RoomMedia roomMedia) {
        this.roomMedia = roomMedia;
    }

    // The person is the token's subject, never something the client sends; there is no body.
    @PostMapping("/{roomId}/media-token")
    MediaAccess mediaToken(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId) {
        return roomMedia.join(UUID.fromString(jwt.getSubject()), roomId);
    }

}
