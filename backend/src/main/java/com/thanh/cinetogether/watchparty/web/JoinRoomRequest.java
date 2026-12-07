package com.thanh.cinetogether.watchparty.web;

import java.util.UUID;

import jakarta.validation.constraints.AssertTrue;

// Joining has two ways in (docs/design/api.md §2.3 B): the invitation code of any room, or the id of a PUBLIC room. Exactly one is
// given; a blank code counts as not given.
record JoinRoomRequest(String inviteCode, UUID roomId) {

    // Bean Validation reads this as the property "joinTarget" and reports it in the error detail.
    @AssertTrue(message = "must be exactly one of inviteCode and roomId")
    boolean isJoinTarget() {
        return usesInviteCode() != (roomId != null);
    }

    boolean usesInviteCode() {
        return inviteCode != null && !inviteCode.isBlank();
    }

}
