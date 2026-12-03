package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.identity.domain.User;
import com.kodegravity.exr.identity.infra.UserRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Day 5.2: the login that hands out a token instead of asking for the password again.
 *
 * <p><b>The one design decision in this class:</b> it does not check the password. It
 * asks {@link AuthenticationManager} to, and that manager runs the very
 * {@code DaoAuthenticationProvider} the HTTP Basic filter runs. So every rule built on
 * Day 4.3 still applies - a suspended account is refused, a locked one is refused
 * before the password is compared, a wrong password increments
 * {@code failed_attempts}, and the fifth one writes {@code locked_until}. Reusing the
 * door is why none of that had to be repeated here; re-implementing `matches(...)`
 * would have quietly dropped all of it.
 *
 * <p><b>Why the row is read a second time.</b> The authenticated principal carries the
 * username and the authorities Spring needs, but not our {@code users.id} - and the
 * token's {@code sub} must be the id, because an email can be changed. One indexed
 * lookup by email is a cheap price for a subject that survives an email change.
 *
 * <p><b>Why there is no {@code @Transactional} here.</b> A login is not a unit of work
 * we own: the failed-attempt write belongs to {@code LoginAttemptService}, which opens
 * its own transaction so the count survives. Wrapping this method in a transaction
 * would only make two writes that must be independent look atomic.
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

        // Day 5.2, first half: a login starts a SESSION, not just a token. The ticket
        // handed out here is the only way to get another pass, and it is stored as a
        // hash in its own family - see RefreshTokenService.openSessionFor.
        //
        // Day 5.5: the session comes FIRST, because its id goes into the access token
        // as `sid`. Minting the pass before the session existed would produce a token
        // that names something the database has never heard of.
        RefreshTokenService.OpenedSession session = sessions.openSessionFor(user, Instant.now());

        String token = tokens.issueUserAccessToken(
                user.getId(), user.getEmail(), user.getRole(), session.familyId());

        return new IssuedSession(token, TokenService.ACCESS_TOKEN_TTL.toSeconds(),
                session.refreshToken(), RefreshTokenService.REFRESH_TOKEN_TTL.toSeconds());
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
     * Day 7.6, the missing half: a token that says which <b>service</b> is calling.
     *
     * <p>No password, no user row, no {@code AuthenticationManager}: the caller has
     * already proved itself with the shared key at the controller, and this only mints
     * the result. Keeping the two apart matters - a service token that also required a
     * password would mean storing a password in every service.
     */
    public IssuedToken issueServiceToken(String serviceName) {
        return new IssuedToken(
                tokens.issueServiceToken(serviceName),
                TokenService.SERVICE_TOKEN_TTL.toSeconds());
    }
}
