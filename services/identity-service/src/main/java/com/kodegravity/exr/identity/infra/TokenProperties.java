package com.kodegravity.exr.identity.infra;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Token lifetimes for identity-service, bound from {@code exr.identity.tokens.*}.
 *
 * <p>The values live in {@code application.yml}; this record only supplies the defaults used
 * when a key is missing, and refuses impossible combinations at startup. A bare number there
 * means milliseconds, which is why every value spells its unit.
 */
@ConfigurationProperties(prefix = "exr.identity.tokens")
public record TokenProperties(
        // How long a user's access token stays valid after sign-in or refresh.
        @DefaultValue("15m") Duration access,
        // How long a service token stays valid. No session id, so it is never revoked early.
        @DefaultValue("5m") Duration service,
        // How long a refresh ticket stays valid before the user must sign in again.
        @DefaultValue("30d") Duration refresh,
        // Skew margin added only to the revocation marker in Redis, never to a token lifetime.
        @DefaultValue("5m") Duration clockSlack) {

    public TokenProperties {
        // Runs at startup: a zero or negative lifetime is always a mistake, so fail loudly here
        // instead of minting a token that is already expired.
        requirePositive("access", access);
        requirePositive("service", service);
        requirePositive("refresh", refresh);
        if (clockSlack.isNegative()) {
            throw new IllegalArgumentException("exr.identity.tokens.clock-slack must not be negative");
        }
    }

    /**
     * Lifetime of the revoked-session marker written to Redis: {@code access + clockSlack}, so
     * 20m with the default values. Derived, never configured, so it cannot drift from the token
     * it has to outlive.
     */
    public Duration revocationMarkerTtl() {
        return access.plus(clockSlack);
    }

    private static void requirePositive(String name, Duration value) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("exr.identity.tokens." + name + " must be greater than zero");
        }
    }
}
