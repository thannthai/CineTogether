package com.thanh.cinetogether.watchparty.web;

import jakarta.validation.constraints.NotBlank;

// Joining is by invitation code for now; joining a PUBLIC room by its id is added with public rooms.
record JoinRoomRequest(@NotBlank String inviteCode) {
}
