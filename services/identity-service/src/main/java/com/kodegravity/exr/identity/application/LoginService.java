package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.identity.domain.User;
import com.kodegravity.exr.identity.infra.UserRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * The login that hands out a token instead of asking for the password again (5.2).
 *
 * <p>The design decision in this class: it does not check the password. {@link AuthenticationManager}
 * does, and that manager runs the same {@code DaoAuthenticationProvider} the HTTP Basic filter runs -
 * so a suspended account is refused, a locked one is refused before the password is compared, a wrong
 * password increments {@code failed_attempts} and the fifth writes {@code locked_until}. All of Day
 * 4.3 comes for free; a private {@code matches(...)} would have silently dropped every one of them.
 *
 * <p>The row is read a second time because the authenticated principal carries the username and
 * authorities but not {@code users.id}, and the token's {@code sub} must be the id - an email can be
 * changed. No {@code @Transactional}: the failed-attempt write belongs to {@code LoginAttemptService},
 * which opens its own, and a transaction here would make two independent writes look atomic.
 */
@Service
public class LoginService {

    private final AuthenticationManager authenticationManager;
    private final UserRepository users;
    private final TokenService tokens;
    private final RefreshTokenService sessions;

    public LoginService(AuthenticationManager authenticationManager,
                        UserRepository users,
                        TokenService tokens,
                        RefreshTokenService sessions) {
        this.authenticationManager = authenticationManager;
        this.users = users;
        this.tokens = tokens;
        this.sessions = sessions;
    }

    /**
     * @throws org.springframework.security.core.AuthenticationException when the
     *         credentials are wrong, the account is locked, or it is suspended - the
     *         caller turns all three into one 401 on purpose.
     */
    public IssuedSession login(String email, String rawPassword) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(email, rawPassword));

        User user = users.findByEmail(authentication.getName())
                .orElseThrow(() -> new IllegalStateException(
                        "authenticated but the row is gone: " + authentication.getName()));

        // The session comes FIRST (5.5): its id goes into the access token as `sid`, so minting the
        // pass before the session existed would produce a token naming a row nobody has.
        RefreshTokenService.OpenedSession session = sessions.openSessionFor(user, Instant.now());

        String token = tokens.issueUserAccessToken(
                user.getId(), user.getEmail(), user.getRole(), session.familyId());

        // The seconds reported to the client are read from the minter, so they cannot disagree with
        // the `exp` stamps above - both come from the same TokenProperties values.
        return new IssuedSession(token, tokens.accessTokenTtl().toSeconds(),
                session.refreshToken(), sessions.refreshTokenTtl().toSeconds());
    }

    /**
     * A password login produces two credentials, so it gets its own record. The service
     * token below keeps {@link IssuedToken} with one field, because a service has no
     * ticket to refresh with - an always-null field would be a lie in the API contract.
     */
    public record IssuedSession(String accessToken, long accessTokenExpiresInSeconds,
                                String refreshToken, long refreshTokenExpiresInSeconds) {
    }

    /** What the client receives. The token, its type, and how long it lasts. */
    public record IssuedToken(String accessToken, long expiresInSeconds) {
    }

    /**
     * A token that says which <b>service</b> is calling (7.6). No password, no user row, no
     * {@code AuthenticationManager}: the caller already proved itself with the shared key at the
     * controller, and this only mints the result.
     */
    public IssuedToken issueServiceToken(String serviceName) {
        return new IssuedToken(
                tokens.issueServiceToken(serviceName),
                tokens.serviceTokenTtl().toSeconds());
    }
}
