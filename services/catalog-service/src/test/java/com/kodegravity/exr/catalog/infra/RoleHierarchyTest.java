package com.kodegravity.exr.catalog.infra;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The role ladder as a rule, not a picture.
 *
 * <p>No Spring context and no database: a hierarchy is a lookup table, so what it answers
 * can be checked with the table alone. The request-level half - that a {@code FREE_USER}
 * token opens a door asking for {@code GUEST} - needs a signed token, so it is shown in
 * Postman at {@code GET /api/catalog/guest/ping}.
 */
class RoleHierarchyTest {

    /** The same bean the service uses; the method is static exactly so a test can hold it. */
    private final RoleHierarchy ladder = SecurityConfig.roleHierarchy();

    /** Every authority the ladder lets a holder of {@code roles} claim. */
    private Set<String> reachable(String... roles) {
        List<GrantedAuthority> held = new ArrayList<>();
        for (String role : roles) {
            held.add(new SimpleGrantedAuthority(role));
        }
        Set<String> result = new TreeSet<>();
        for (GrantedAuthority authority : ladder.getReachableGrantedAuthorities(held)) {
            result.add(authority.getAuthority());
        }
        return result;
    }

    @Test
    void aFreeUserReachesTheGuestDoorAndNothingAbove() {
        assertThat(reachable("ROLE_FREE_USER"))
                .containsExactlyInAnyOrder("ROLE_FREE_USER", "ROLE_GUEST");
    }

    @Test
    void theTopOfTheLadderReachesEveryRungBelowIt() {
        assertThat(reachable("ROLE_DEVELOPER"))
                .containsExactlyInAnyOrder("ROLE_DEVELOPER", "ROLE_ADMIN", "ROLE_PAID_USER",
                        "ROLE_FREE_USER", "ROLE_GUEST");
    }

    @Test
    void aPaidUserIsStillRefusedAtTheAdminDoor() {
        assertThat(reachable("ROLE_PAID_USER"))
                .doesNotContain("ROLE_ADMIN", "ROLE_DEVELOPER");
    }

    @Test
    void aServiceTokenGainsNothingFromTheLadder() {
        assertThat(reachable("ROLE_SERVICE")).containsExactlyInAnyOrder("ROLE_SERVICE");
    }
}
