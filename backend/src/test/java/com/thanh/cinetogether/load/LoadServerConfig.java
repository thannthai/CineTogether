package com.thanh.cinetogether.load;

import java.time.Instant;
import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Replaces the Supabase token check for the load server: the token {@code load.<user id>} is accepted for that user, anything else is not. */
@TestConfiguration(proxyBeanMethods = false)
class LoadServerConfig {

    static final String PREFIX = "load.";

    static String tokenFor(UUID userId) {
        return PREFIX + userId;
    }

    @Bean
    @Primary
    JwtDecoder loadJwtDecoder() {
        return token -> {
            if (!token.startsWith(PREFIX)) {
                throw new BadJwtException("not a load token");
            }
            try {
                UUID userId = UUID.fromString(token.substring(PREFIX.length()));
                Instant now = Instant.now();
                return Jwt.withTokenValue(token).header("alg", "none").subject(userId.toString()).issuedAt(now)
                        .expiresAt(now.plusSeconds(3600)).build();
            } catch (IllegalArgumentException e) {
                throw new BadJwtException("not a load token");
            }
        };
    }

}
