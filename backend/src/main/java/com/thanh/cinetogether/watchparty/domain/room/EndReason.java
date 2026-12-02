package com.thanh.cinetogether.watchparty.domain.room;

// Why a room ended; the same values as the end_reason column.
public enum EndReason {
    HOST_ENDED,
    MAX_LIFETIME,
    EMPTY_TIMEOUT,
    LAST_MEMBER_LEFT
}
