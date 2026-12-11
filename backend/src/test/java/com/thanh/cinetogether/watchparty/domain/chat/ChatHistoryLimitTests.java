package com.thanh.cinetogether.watchparty.domain.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.thanh.cinetogether.watchparty.domain.room.InvalidPagingException;

// How many recent messages may be asked for (api.md §2.3 D): 50 by default and at most; a value outside 1 to 50 is refused, not corrected.
class ChatHistoryLimitTests {

    @Test
    void withoutAValueItIsFifty() {
        assertThat(ChatHistoryLimit.of(null).value()).isEqualTo(50);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 25, 50})
    void aValueInRangeIsKept(int value) {
        assertThat(ChatHistoryLimit.of(value).value()).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 51, 1000})
    void aValueOutOfRangeIsRefused(int value) {
        assertThatThrownBy(() -> ChatHistoryLimit.of(value)).isInstanceOf(InvalidPagingException.class);
    }

}
