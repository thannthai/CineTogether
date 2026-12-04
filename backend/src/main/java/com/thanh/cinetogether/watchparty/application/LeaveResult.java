package com.thanh.cinetogether.watchparty.application;

import java.util.UUID;

/** What a user gets back from leaving (api.md §2.3 E); {@code newHostUserId} is set only when the Host handed the room over. */
public record LeaveResult(Outcome outcome, UUID newHostUserId) {

    public enum Outcome {
        LEFT,
        HOST_TRANSFERRED,
        ROOM_ENDED
    }

}
