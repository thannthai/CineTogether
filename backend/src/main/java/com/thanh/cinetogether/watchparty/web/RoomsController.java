package com.thanh.cinetogether.watchparty.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.watchparty.application.CreatedRoom;
import com.thanh.cinetogether.watchparty.application.JoinedRoom;
import com.thanh.cinetogether.watchparty.application.LeaveResult;
import com.thanh.cinetogether.watchparty.application.RoomSnapshot;
import com.thanh.cinetogether.watchparty.application.TransferResult;
import com.thanh.cinetogether.watchparty.application.Rooms;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/rooms")
class RoomsController {

    private final Rooms rooms;

    RoomsController(Rooms rooms) {
        this.rooms = rooms;
    }

    // The creator, and so the Host, is always the token's subject, never something the client sends.
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CreatedRoom create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRoomRequest request) {
        return rooms.create(UUID.fromString(jwt.getSubject()), request.visibilityOrDefault(), request.movieSelection());
    }

    // The user who joins is the token's subject, never something the client sends. The request has already been checked to hold
    // exactly one of the invitation code and the room id.
    @PostMapping("/join")
    JoinedRoom join(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody JoinRoomRequest request) {
        UUID userId = UUID.fromString(jwt.getSubject());
        return request.usesInviteCode() ? rooms.join(userId, request.inviteCode()) : rooms.joinPublic(userId, request.roomId());
    }

    // The reader is the token's subject; the room itself decides whether they hold a seat in it.
    @GetMapping("/{roomId}")
    RoomSnapshot snapshot(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId) {
        return rooms.snapshot(UUID.fromString(jwt.getSubject()), roomId);
    }

    // The one who leaves is the token's subject; there is no body, so nobody can make someone else leave.
    @PostMapping("/{roomId}/leave")
    LeaveResult leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId) {
        return rooms.leave(UUID.fromString(jwt.getSubject()), roomId);
    }

    // Host-only (the room checks it): the Host is the token's subject, never something the client sends.
    @PostMapping("/{roomId}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void end(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId) {
        rooms.end(UUID.fromString(jwt.getSubject()), roomId);
    }

    @PostMapping("/{roomId}/transfer-host")
    TransferResult transferHost(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId,
                                @Valid @RequestBody TransferHostRequest request) {
        return rooms.transferHost(UUID.fromString(jwt.getSubject()), roomId, request.targetMembershipId());
    }

    @PostMapping("/{roomId}/members/{membershipId}/kick")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void kick(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId, @PathVariable UUID membershipId) {
        rooms.kick(UUID.fromString(jwt.getSubject()), roomId, membershipId);
    }

}
