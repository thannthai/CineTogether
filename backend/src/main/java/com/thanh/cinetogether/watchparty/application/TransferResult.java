package com.thanh.cinetogether.watchparty.application;

import java.util.UUID;

/** What the Host gets back from handing the room over: the user who is the Host now (api.md §2.3 F). */
public record TransferResult(UUID hostUserId) {
}
