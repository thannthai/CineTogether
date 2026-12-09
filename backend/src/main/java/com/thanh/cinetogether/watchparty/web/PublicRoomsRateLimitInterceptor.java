package com.thanh.cinetogether.watchparty.web;

import java.time.Clock;
import java.time.Instant;

import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.thanh.cinetogether.watchparty.domain.ratelimit.FixedWindowRateLimiter;
import com.thanh.cinetogether.watchparty.domain.ratelimit.RateLimitedException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Runs before the controller of the public rooms. A client is told apart by the address of the connection. Behind a proxy that address
// is the proxy's, so the forwarded address must be trusted for this to tell clients apart (server.forward-headers-strategy): to be
// checked on the deployed service (plan 6.3). The refusal is an exception, answered as 429 by WatchPartyExceptionHandler.
class PublicRoomsRateLimitInterceptor implements HandlerInterceptor {

    private final FixedWindowRateLimiter limiter;
    private final Clock clock;

    PublicRoomsRateLimitInterceptor(FixedWindowRateLimiter limiter, Clock clock) {
        this.limiter = limiter;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // The browser's preflight question is not a use of the endpoint.
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        FixedWindowRateLimiter.Decision decision = limiter.check(request.getRemoteAddr(), Instant.now(clock));
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
        return true;
    }

}
