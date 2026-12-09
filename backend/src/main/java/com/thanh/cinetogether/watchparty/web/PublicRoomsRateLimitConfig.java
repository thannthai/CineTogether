package com.thanh.cinetogether.watchparty.web;

import java.time.Clock;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;

// Puts the limit in front of the two public endpoints and nothing else.
@Configuration(proxyBeanMethods = false)
class PublicRoomsRateLimitConfig implements WebMvcConfigurer {

    private final FixedWindowRateLimiter limiter;
    private final Clock clock;

    PublicRoomsRateLimitConfig(FixedWindowRateLimiter limiter, Clock clock) {
        this.limiter = limiter;
        this.clock = clock;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PublicRoomsRateLimitInterceptor(limiter, clock))
                .addPathPatterns("/api/v1/public-rooms", "/api/v1/public-rooms/**");
    }

}
