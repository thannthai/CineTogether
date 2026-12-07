package com.thanh.cinetogether.watchparty.web;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

// The member who is to become the Host, by membership id (api.md §2.3 F).
record TransferHostRequest(@NotNull UUID targetMembershipId) {
}
