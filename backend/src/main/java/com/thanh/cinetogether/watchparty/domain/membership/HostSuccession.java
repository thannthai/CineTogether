package com.thanh.cinetogether.watchparty.domain.membership;

import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;

public final class HostSuccession {

    // Lowercase hex of a UUID has a fixed layout, so comparing the text equals comparing the bytes, which is how
    // PostgreSQL orders a uuid. UUID.compareTo reads the first half as a signed number and would order 8000... first.
    private static final Comparator<MemberRef> EARLIEST_JOINED_THEN_SMALLER_ID =
            Comparator.comparing(MemberRef::joinedAt).thenComparing(member -> member.membershipId().toString());

    private HostSuccession() {
    }

    // The next Host: the CONNECTED member who joined earliest; on equal join times the smaller membership id.
    public static Optional<MemberRef> successor(Collection<MemberRef> members) {
        return members.stream()
                .filter(member -> member.status() == MembershipStatus.CONNECTED)
                .min(EARLIEST_JOINED_THEN_SMALLER_ID);
    }

}
