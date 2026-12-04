package com.thanh.cinetogether.watchparty.domain.membership;

import java.util.UUID;

/** What a voluntary leave does to the room (watch-party.md §5.2); {@code newHostUserId} is set only for HOST_TRANSFERRED. */
public record LeaveDecision(Kind kind, UUID newHostUserId) {

    public enum Kind {
        /** An ordinary member left; the Host does not change. */
        MEMBER_LEFT,
        /** Case A: the Host left and a connected member takes over. */
        HOST_TRANSFERRED,
        /** Case B: the Host left, only reservations remain; the room stays active with no Host. */
        AWAITING_HOST,
        /** Case C: the Host left and nobody is left; the room ends. */
        ROOM_ENDED
    }

}
