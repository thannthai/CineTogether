package com.thanh.cinetogether.watchparty.application;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import com.thanh.cinetogether.identity.DisplayNameLookup;
import com.thanh.cinetogether.watchparty.domain.chat.ChatContent;
import com.thanh.cinetogether.watchparty.domain.chat.ChatHistoryLimit;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipRules;
import com.thanh.cinetogether.watchparty.domain.membership.MembershipStatus;
import com.thanh.cinetogether.watchparty.domain.room.MembershipRequiredException;
import com.thanh.cinetogether.watchparty.domain.room.RoomEndedException;
import com.thanh.cinetogether.watchparty.domain.room.RoomNotFoundException;
import com.thanh.cinetogether.watchparty.domain.room.SessionReplacedException;
import com.thanh.cinetogether.watchparty.persistence.RoomChatMessage;
import com.thanh.cinetogether.watchparty.persistence.RoomChatMessages;
import com.thanh.cinetogether.watchparty.persistence.RoomMembership;
import com.thanh.cinetogether.watchparty.persistence.RoomMemberships;

/** The chat of a room (FR-CHAT-01 to FR-CHAT-06). Every operation runs in the room frame, so the room is locked, checked and up to date first. */
@Service
public class RoomChat {

    private final RoomOperations operations;
    private final RoomMemberships memberships;
    private final RoomChatMessages messages;
    private final DisplayNameLookup displayNames;
    private final ApplicationEventPublisher events;

    RoomChat(RoomOperations operations, RoomMemberships memberships, RoomChatMessages messages, DisplayNameLookup displayNames,
             ApplicationEventPublisher events) {
        this.operations = operations;
        this.memberships = memberships;
        this.messages = messages;
        this.displayNames = displayNames;
        this.events = events;
    }

    // A connected member says something to the room. The sender must be CONNECTED and speak over their current connection (a replaced one
    // is refused, as for a playback command). The text is checked first: a bad message needs no lock.
    public ChatMessage send(UUID userId, UUID roomId, UUID connectionId, String content) {
        String text = ChatContent.validated(content);
        RoomOutcome<RoomChatMessage> outcome = operations.run(roomId, (room, now) -> {
            RoomMembership sender = memberships.findByRoomIdAndUserId(room.getId(), userId)
                    .filter(member -> member.getStatus() == MembershipStatus.CONNECTED)
                    .orElseThrow(MembershipRequiredException::new);
            if (!connectionId.equals(sender.getConnectionId())) {
                throw new SessionReplacedException();
            }
            return messages.save(RoomChatMessage.create(room.getId(), userId, text, now));
        });
        return switch (outcome) {
            case RoomOutcome.Done<RoomChatMessage> done -> {
                // The name is read after the commit, so the room lock is not held for it.
                ChatMessage message = toMessage(done.value(), displayNames.displayNames(List.of(userId)).get(userId));
                events.publishEvent(new RoomEvent.ChatPosted(roomId, message));
                yield message;
            }
            case RoomOutcome.Ended<RoomChatMessage> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<RoomChatMessage> gone -> throw new RoomNotFoundException();
        };
    }

    // The latest messages of the room, oldest first, for anybody who holds a seat in it: connected, or reserved and still within the deadline
    // (a member coming back reads the history before connecting). Same frame as the snapshot, so a room past its deadline is ended here and
    // refused, and no history is read from a room that is over (FR-CHAT-04).
    public List<ChatMessage> recent(UUID userId, UUID roomId, Integer limit) {
        ChatHistoryLimit howMany = ChatHistoryLimit.of(limit);
        RoomOutcome<List<RoomChatMessage>> outcome = operations.run(roomId, (room, now) -> {
            memberships.findByRoomIdAndUserId(room.getId(), userId)
                    .map(RoomMembership::toState)
                    .filter(member -> MembershipRules.occupiesSlot(member.status(), member.reconnectDeadlineAt(), now))
                    .orElseThrow(MembershipRequiredException::new);
            List<RoomChatMessage> newestFirst = messages.findByRoomIdOrderByCreatedAtDescIdDesc(room.getId(), Limit.of(howMany.value()));
            List<RoomChatMessage> oldestFirst = new ArrayList<>(newestFirst);
            Collections.reverse(oldestFirst);
            return oldestFirst;
        });
        return switch (outcome) {
            case RoomOutcome.Done<List<RoomChatMessage>> done -> {
                // One query for every name, after the commit.
                Map<UUID, String> names = displayNames.displayNames(done.value().stream().map(RoomChatMessage::getSenderUserId).distinct().toList());
                yield done.value().stream().map(stored -> toMessage(stored, names.get(stored.getSenderUserId()))).toList();
            }
            case RoomOutcome.Ended<List<RoomChatMessage>> ended -> throw new RoomEndedException(ended.reason());
            case RoomOutcome.NotFound<List<RoomChatMessage>> gone -> throw new RoomNotFoundException();
        };
    }

    private static ChatMessage toMessage(RoomChatMessage stored, String senderName) {
        return new ChatMessage(stored.getId(), stored.getSenderUserId(), senderName, stored.getContent(), stored.getCreatedAt());
    }

}
