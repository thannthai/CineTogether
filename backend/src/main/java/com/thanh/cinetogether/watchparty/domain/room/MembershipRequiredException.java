package com.thanh.cinetogether.watchparty.domain.room;

/** The user holds no seat in the room (never joined, left, was removed or ran out); the reason is not told apart. */
public class MembershipRequiredException extends RuntimeException {

    public MembershipRequiredException() {
        super("You are not a member of this room.");
    }

}
