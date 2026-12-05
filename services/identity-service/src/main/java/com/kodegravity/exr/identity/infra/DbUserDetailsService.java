package com.kodegravity.exr.identity.infra;

import com.kodegravity.exr.identity.domain.User;
import com.kodegravity.exr.identity.domain.UserStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * The bridge between our {@code users} table and Spring Security: it answers the one question the
 * framework asks - "who is this username, and may they log in?".
 *
 * <p>Once this bean exists, Boot's generated {@code user} account and its random startup password
 * disappear. A {@code UserDetailsService} plus a {@code PasswordEncoder} is all
 * {@code DaoAuthenticationProvider} needs, so none of the authentication below is re-implemented.
 *
 * <p>Two protections come free and must not be undone: an unknown email becomes the same
 * {@code BadCredentialsException} a wrong password produces (no enumeration), and the provider runs
 * a dummy hash so both take the same time (no timing oracle).
 */
@Service
public class DbUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public DbUserDetailsService(UserRepository users) {
        this.users = users;
    }

    // The framework calls this with no transaction open, so the read must open one.
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = users.findByEmail(username)
                .orElseThrow(() -> new UsernameNotFoundException("No account for " + username));

        return org.springframework.security.core.userdetails.User
                .withUsername(user.getEmail())
                .password(user.getPasswordHash())
                // Spring's convention: hasRole("FREE_USER") looks for the authority ROLE_FREE_USER.
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())))
                // Account STATE is separate from the password. All three refusals end as one 401, but
                // the reason stays distinct so an admin can tell a lockout from a suspension.
                // `locked_until` expires by itself, which is why no background job clears it.
                .disabled(user.getStatus() == UserStatus.SUSPENDED)
                .accountLocked(user.getStatus() == UserStatus.LOCKED
                        || user.isTemporarilyLocked(Instant.now()))
                .build();
    }
}
