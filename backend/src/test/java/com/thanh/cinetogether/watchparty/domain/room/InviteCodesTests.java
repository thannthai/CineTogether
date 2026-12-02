package com.thanh.cinetogether.watchparty.domain.room;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

// Rules: docs/design/database.md §3.2 (invite_code is unique, random and cryptographically secure).
class InviteCodesTests {

    // A source that returns the same byte every time, so the code it produces is known in advance.
    private static RandomGenerator filledWith(byte value) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return value;
            }

            @Override
            public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, value);
            }
        };
    }

    @Test
    void aCodeFitsTheDatabaseColumn() {
        String code = InviteCodes.secure().next();

        assertThat(code).isNotEmpty().hasSizeLessThanOrEqualTo(64);
    }

    @Test
    void aCodeUsesOnlyCharactersThatAreSafeInAUrl() {
        String code = InviteCodes.secure().next();

        assertThat(code).matches("[A-Za-z0-9_-]+");
    }

    @Test
    void codesDoNotRepeat() {
        InviteCodes codes = InviteCodes.secure();
        Set<String> seen = new HashSet<>();

        for (int i = 0; i < 1000; i++) {
            seen.add(codes.next());
        }

        assertThat(seen).hasSize(1000);
    }

    // 16 random bytes are 128 bits, which Base64 writes as 22 characters.
    @Test
    void sixteenZeroBytesBecomeTwentyTwoAs() {
        assertThat(new InviteCodes(filledWith((byte) 0)).next()).isEqualTo("A".repeat(22));
    }

    // Base64 would use '/' here; in a URL path it must be '_'.
    @Test
    void theUrlSafeAlphabetIsUsedAndNoPaddingIsAdded() {
        assertThat(new InviteCodes(filledWith((byte) 0xFF)).next()).isEqualTo("_".repeat(21) + "w");
    }

}
