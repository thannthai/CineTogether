package com.thanh.cinetogether.watchparty.web;

import java.time.Clock;
import java.time.Instant;

import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;
import com.thanh.cinetogether.watchparty.domain.ratelimit.RateLimitedException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Runs after security, so the caller is the token's subject: a user who makes this kind of request over and over is refused with 429
// (answered by WatchPartyExceptionHandler). Each interceptor counts its own action, so joining many times does not use up the creations.
// Only POST is counted (a read is not limited here), and a request without a user is left to security.
class UserRateLimitInterceptor implements HandlerInterceptor {

    private final FixedWindowRateLimiter limiter;
    private final Clock clock;
    private final String action;

    UserRateLimitInterceptor(FixedWindowRateLimiter limiter, Clock clock, String action) {
        this.limiter = limiter;
        this.clock = clock;
        this.action = action;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication.getName() == null) {
            return true;
        }
        FixedWindowRateLimiter.Decision decision = limiter.check(action + ":" + authentication.getName(), Instant.now(clock));
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
        return true;
    }

}
