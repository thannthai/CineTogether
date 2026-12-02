package com.thanh.cinetogether.watchparty.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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

}
