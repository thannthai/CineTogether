package com.thanh.cinetogether.watchparty.web;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.thanh.cinetogether.watchparty.application.ChatMessage;
import com.thanh.cinetogether.watchparty.application.RoomChat;

@RestController
@RequestMapping("/api/v1/rooms/{roomId}/messages")
class RoomMessagesController {

    private final RoomChat chat;

    RoomMessagesController(RoomChat chat) {
        this.chat = chat;
    }

    record Messages(List<ChatMessage> items) {
    }

    // The reader is the token's subject; the room decides whether they hold a seat. The limit is checked by the rules, not here.
    @GetMapping
    Messages recent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID roomId, @RequestParam(required = false) Integer limit) {
        return new Messages(chat.recent(UUID.fromString(jwt.getSubject()), roomId, limit));
    }

}
