package com.thanh.cinetogether.watchparty.web;

import java.time.Clock;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;

// The limits per user on the three calls that make rooms and seats: creating a room (it fills the database), joining one, and asking for a media
// token (each takes a database connection of a small pool). In memory like the other limits, so right for one instance. The numbers are far above
// what a person does and well below what a script does.
@Configuration(proxyBeanMethods = false)
class RoomsRateLimitConfig implements WebMvcConfigurer {

    private final FixedWindowRateLimiter create;
    private final FixedWindowRateLimiter entry;
    private final Clock clock;

    RoomsRateLimitConfig(@Value("${app.rate-limit.rooms.create.max-requests:10}") int createMax,
                         @Value("${app.rate-limit.rooms.entry.max-requests:30}") int entryMax,
                         @Value("${app.rate-limit.rooms.window:1m}") Duration window, Clock clock) {
        this.create = new FixedWindowRateLimiter(createMax, window);
        this.entry = new FixedWindowRateLimiter(entryMax, window);
        this.clock = clock;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new UserRateLimitInterceptor(create, clock, "create")).addPathPatterns("/api/v1/rooms");
        registry.addInterceptor(new UserRateLimitInterceptor(entry, clock, "join")).addPathPatterns("/api/v1/rooms/join");
        registry.addInterceptor(new UserRateLimitInterceptor(entry, clock, "media-token")).addPathPatterns("/api/v1/rooms/*/media-token");
    }

}
