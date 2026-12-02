package com.thanh.cinetogether.watchparty.domain.room;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.random.RandomGenerator;

// Invitation codes: unguessable, URL-safe, and short enough for the invite_code column (64 characters).
public final class InviteCodes {

    // 16 bytes are 128 bits of randomness and 22 characters once encoded.
    private static final int CODE_BYTES = 16;
    private static final Base64.Encoder URL_SAFE = Base64.getUrlEncoder().withoutPadding();

    private final RandomGenerator random;

    public InviteCodes(RandomGenerator random) {
        this.random = random;
    }

    public static InviteCodes secure() {
        return new InviteCodes(new SecureRandom());
    }

    public String next() {
        byte[] bytes = new byte[CODE_BYTES];
        random.nextBytes(bytes);
        return URL_SAFE.encodeToString(bytes);
    }

}
