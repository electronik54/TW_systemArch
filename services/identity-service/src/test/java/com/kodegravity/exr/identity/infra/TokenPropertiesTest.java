package com.kodegravity.exr.identity.infra;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The one rule the marker TTL exists to keep: the marker in Redis lives longer than the token it
 * denies, and it is derived rather than configured so the two cannot drift.
 */
class TokenPropertiesTest {

    @Test
    @DisplayName("the revocation marker lives access + clock-slack")
    void markerTtlIsAccessPlusSlack() {
        TokenProperties properties = new TokenProperties(
                Duration.ofMinutes(15), Duration.ofMinutes(5), Duration.ofDays(30), Duration.ofMinutes(5));

        assertThat(properties.revocationMarkerTtl()).isEqualTo(Duration.ofMinutes(20));
    }

    @Test
    @DisplayName("a longer access token lengthens the marker without anyone editing a second value")
    void markerFollowsTheAccessToken() {
        TokenProperties properties = new TokenProperties(
                Duration.ofMinutes(30), Duration.ofMinutes(5), Duration.ofDays(30), Duration.ofMinutes(5));

        // This is the bug 5.6 prevents: 30m token, unchanged 15m marker, revoked token revives at 15m.
        assertThat(properties.revocationMarkerTtl()).isEqualTo(Duration.ofMinutes(35));
    }

    @Test
    @DisplayName("a zero lifetime or a negative slack is refused at startup, not at first login")
    void impossibleValuesAreRefused() {
        assertThatThrownBy(() -> new TokenProperties(
                Duration.ZERO, Duration.ofMinutes(5), Duration.ofDays(30), Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("access");

        assertThatThrownBy(() -> new TokenProperties(
                Duration.ofMinutes(15), Duration.ofMinutes(5), Duration.ofDays(30), Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clock-slack");
    }
}
