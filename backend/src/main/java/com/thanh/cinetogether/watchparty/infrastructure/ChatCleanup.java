package com.thanh.cinetogether.watchparty.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the chat of rooms that have ended (BR-CHAT-02, FR-CHAT-05: within 24 hours). Nobody can read it any more (a room that ended
 * refuses everything), so there is no reason to wait. No room lock is needed: a message is only ever stored under the room lock, a room
 * never goes back from ENDED, so once a room is ENDED nothing can add to its chat while this deletes it.
 */
@Component
public class ChatCleanup {

    private static final Logger log = LoggerFactory.getLogger(ChatCleanup.class);

    private final JdbcClient jdbc;
    private final boolean enabled;

    ChatCleanup(JdbcClient jdbc, @Value("${app.watch-party.chat-cleanup.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.watch-party.chat-cleanup.interval:1h}")
    void cleanOnSchedule() {
        if (!enabled) {
            return;
        }
        try {
            int deleted = deleteChatOfEndedRooms();
            if (deleted > 0) {
                log.info("Chat cleanup: {} messages of ended rooms deleted.", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("Chat cleanup failed; it will try again at the next run", e);
        }
    }

    // Returns how many messages were deleted. A single statement, so it is one transaction.
    public int deleteChatOfEndedRooms() {
        return jdbc.sql("DELETE FROM room_chat_messages m USING watch_rooms r WHERE m.room_id = r.id AND r.status = 'ENDED'").update();
    }

}
