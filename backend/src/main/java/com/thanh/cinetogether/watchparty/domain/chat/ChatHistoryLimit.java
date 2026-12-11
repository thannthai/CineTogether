package com.thanh.cinetogether.watchparty.domain.chat;

import com.thanh.cinetogether.watchparty.domain.room.InvalidPagingException;

/** How many recent messages are asked for (api.md §2.3 D): 50 by default, and never more. */
public record ChatHistoryLimit(int value) {

    public static final int DEFAULT = 50;
    public static final int MAX = 50;

    public ChatHistoryLimit {
        if (value < 1 || value > MAX) {
            throw new InvalidPagingException("limit must be between 1 and " + MAX + ".");
        }
    }

    public static ChatHistoryLimit of(Integer limit) {
        return new ChatHistoryLimit(limit == null ? DEFAULT : limit);
    }

}
