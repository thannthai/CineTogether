package com.thanh.cinetogether.watchparty.infrastructure;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;
import com.thanh.cinetogether.watchparty.domain.room.InviteCodes;
import com.thanh.cinetogether.watchparty.domain.room.RoomPolicy;

@Configuration(proxyBeanMethods = false)
class WatchPartyConfig {

    @Bean
    RoomPolicy roomPolicy() {
        return RoomPolicy.standard();
    }

    @Bean
    InviteCodes inviteCodes() {
        return InviteCodes.secure();
    }

    // The limit on the public rooms, which anybody may call without a token (api.md §2.4). One limit for both endpoints.
    @Bean
    FixedWindowRateLimiter publicRoomsRateLimiter(@Value("${app.rate-limit.public-rooms.max-requests}") int maxRequests,
                                                  @Value("${app.rate-limit.public-rooms.window}") Duration window) {
        return new FixedWindowRateLimiter(maxRequests, window);
    }

}
