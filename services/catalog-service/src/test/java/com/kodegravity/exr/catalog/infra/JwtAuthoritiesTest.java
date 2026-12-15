package com.kodegravity.exr.catalog.infra;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The token-to-authority step: the one place a refusal can come from nothing.
 *
 * <p>A 403 looks identical whether the role was checked and refused or never arrived at all,
 * so this class pins the conversion itself - claim {@code roles} in, Spring authority out, no
 * invented prefix. {@link RoleHierarchyTest} starts from authorities a human wrote down, so it
 * cannot notice a converter that produces none; that is why every door answered 403 until the
 * converter existed.
 */
class JwtAuthoritiesTest {

    /** The bean the service installs, taken from the class under test. */
    private final JwtAuthenticationConverter converter = new SecurityConfig().jwtAuthenticationConverter();

    /** The authorities Spring would see for a token carrying {@code roles}. */
    private Set<String> authoritiesFor(List<String> roles) {
        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject("629f6c4f-3937-4d2f-81a0-0c82da7d4051")
                .claim("roles", roles)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();

        AbstractAuthenticationToken authentication = converter.convert(token);
        Set<String> result = new LinkedHashSet<>();
        authentication.getAuthorities().forEach(authority -> result.add(authority.getAuthority()));
        return result;
    }

    @Test
    void theRolesClaimBecomesAnAuthorityWithNoExtraPrefix() {
        assertThat(authoritiesFor(List.of("ROLE_FREE_USER"))).containsExactly("ROLE_FREE_USER");
    }

    @Test
    void aServiceTokenKeepsOnlyItsOwnRole() {
        assertThat(authoritiesFor(List.of("ROLE_SERVICE"))).containsExactly("ROLE_SERVICE");
    }

    @Test
    void theConvertedAuthorityStillReachesGuestThroughTheLadder() {
        RoleHierarchy ladder = SecurityConfig.roleHierarchy();
        List<GrantedAuthority> held = new ArrayList<>();
        for (String name : authoritiesFor(List.of("ROLE_FREE_USER"))) {
            held.add(new SimpleGrantedAuthority(name));
        }

        assertThat(ladder.getReachableGrantedAuthorities(held))
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_GUEST");
    }
}