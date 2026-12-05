package com.kodegravity.exr.identity.api;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Two endpoints, so the security policy can be seen rather than believed: {@code /api/public/ping}
 * must answer without credentials, {@code /api/me} must not.
 *
 * <p>No authentication code here - no null check, no token parsing, no filter. Each method is only
 * reached once the chain has already allowed the caller, which is the point of keeping the rule in
 * the chain instead of in every method.
 */
@RestController
@RequestMapping("/api")
public class IdentityController {

    /** Reachable by anyone - the rule for it is {@code permitAll()}. */
    @GetMapping("/public/ping")
    public Map<String, String> ping() {
        return Map.of("status", "up");
    }

    /**
     * Whoever reaches this line is already authenticated, so the principal is free. The name is
     * what the chain resolved: with Basic it is the username, with a token it is the subject claim.
     */
    @GetMapping("/me")
    public Map<String, String> me(Authentication authentication) {
        return Map.of(
                "name", authentication.getName(),
                "authorities", authentication.getAuthorities().toString());
    }
}
