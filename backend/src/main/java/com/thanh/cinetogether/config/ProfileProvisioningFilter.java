package com.thanh.cinetogether.config;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import com.thanh.cinetogether.identity.ProfileProvisioner;

import tools.jackson.databind.json.JsonMapper;

/**
 * Runs after the bearer token is validated and ensures the caller has a profile. Not a bean: Spring Boot would
 * register a filter bean a second time in the servlet chain, outside Spring Security.
 */
class ProfileProvisioningFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ProfileProvisioningFilter.class);

    private final ProfileProvisioner profileProvisioner;
    private final JsonMapper jsonMapper;

    ProfileProvisioningFilter(ProfileProvisioner profileProvisioner, JsonMapper jsonMapper) {
        this.profileProvisioner = profileProvisioner;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken authentication) {
            try {
                profileProvisioner.ensureProfile(authentication.getToken());
            } catch (RuntimeException e) {
                // Later steps assume the profile exists, so the request stops here. This runs before any controller, so their error handler
                // cannot answer: a database that does not answer is told as 503, any other failure is left to fail as before.
                if (!DatabaseUnavailable.is(e)) {
                    throw e;
                }
                log.warn("The database is not available to create a profile: {}", e.toString());
                response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
                response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                jsonMapper.writeValue(response.getOutputStream(), DatabaseUnavailable.problem());
                return;
            }
        }
        chain.doFilter(request, response);
    }

}
