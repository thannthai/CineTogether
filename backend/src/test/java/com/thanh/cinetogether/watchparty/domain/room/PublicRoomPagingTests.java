package com.thanh.cinetogether.watchparty.domain.room;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

// The page and size of the public room list (docs/design/api.md §2.4): page from 0, size 20 by default and at most 50. A value out
// of range is refused (not quietly cut), as in the movie list.
class PublicRoomPagingTests {

    @Test
    void theDefaultsArePageZeroAndSizeTwenty() {
        PublicRoomPaging paging = PublicRoomPaging.of(null, null);

        assertThat(paging.page()).isZero();
        assertThat(paging.size()).isEqualTo(20);
    }

    @Test
    void theLimitsAreAccepted() {
        assertThat(PublicRoomPaging.of(0, 1).size()).isEqualTo(1);
        assertThat(PublicRoomPaging.of(7, 50)).isEqualTo(new PublicRoomPaging(7, 50));
    }

    @ParameterizedTest
    @CsvSource({"-1, 20", "0, 0", "0, 51", "0, -5"})
    void aPageOrSizeOutOfRangeIsRefused(int page, int size) {
        assertThatThrownBy(() -> PublicRoomPaging.of(page, size)).isInstanceOf(InvalidPagingException.class);
    }

}
