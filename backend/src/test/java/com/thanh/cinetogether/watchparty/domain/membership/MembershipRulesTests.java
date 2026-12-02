package com.thanh.cinetogether.watchparty.domain.membership;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

// Rules: docs/design/watch-party.md §2.3 and requirements FR-CONN-08.
class MembershipRulesTests {

    private static final Instant NOW = Instant.parse("2026-11-15T08:00:00Z");

    @Test
    void connectedMemberTakesASlot() {
        assertThat(MembershipRules.occupiesSlot(MembershipStatus.CONNECTED, null, NOW)).isTrue();
        assertThat(MembershipRules.effectiveStatus(MembershipStatus.CONNECTED, null, NOW))
                .isEqualTo(MembershipStatus.CONNECTED);
    }

    @Test
    void disconnectedMemberBeforeTheDeadlineKeepsItsSlot() {
        Instant deadline = NOW.plusSeconds(10);

        assertThat(MembershipRules.occupiesSlot(MembershipStatus.DISCONNECTED, deadline, NOW)).isTrue();
        assertThat(MembershipRules.effectiveStatus(MembershipStatus.DISCONNECTED, deadline, NOW))
                .isEqualTo(MembershipStatus.DISCONNECTED);
    }

    @Test
    void disconnectedMemberPastTheDeadlineIsExpiredAndFreesTheSlot() {
        Instant deadline = NOW.minusSeconds(1);

        assertThat(MembershipRules.effectiveStatus(MembershipStatus.DISCONNECTED, deadline, NOW))
                .isEqualTo(MembershipStatus.EXPIRED);
        assertThat(MembershipRules.occupiesSlot(MembershipStatus.DISCONNECTED, deadline, NOW)).isFalse();
    }

    // The reservation lasts until the deadline: at the deadline itself it is over.
    @Test
    void disconnectedMemberAtTheDeadlineIsAlreadyExpired() {
        assertThat(MembershipRules.effectiveStatus(MembershipStatus.DISCONNECTED, NOW, NOW))
                .isEqualTo(MembershipStatus.EXPIRED);
        assertThat(MembershipRules.occupiesSlot(MembershipStatus.DISCONNECTED, NOW, NOW)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = MembershipStatus.class, names = {"LEFT", "REMOVED", "EXPIRED"})
    void leftRemovedAndExpiredMembersNeverTakeASlot(MembershipStatus stored) {
        assertThat(MembershipRules.occupiesSlot(stored, null, NOW)).isFalse();
        assertThat(MembershipRules.effectiveStatus(stored, null, NOW)).isEqualTo(stored);
    }

}
