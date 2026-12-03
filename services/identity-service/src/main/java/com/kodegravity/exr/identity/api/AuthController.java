package com.kodegravity.exr.identity.api;

import com.kodegravity.exr.identity.application.LoginService;
import com.kodegravity.exr.identity.application.RefreshTokenService;
import com.kodegravity.exr.identity.application.TokenService;
import com.kodegravity.exr.identity.application.UserAccountService;
import com.kodegravity.exr.identity.domain.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/**
 * The registration door. Deliberately thin: it translates JSON, calls one
 * service method, and maps the result to a status code. No hashing, no
 * validation logic, no repository.
 *
 * <p><b>Why the response is a record and not the {@link User} entity.</b> An
 * entity is a live database object with a version counter and a password hash on
 * it. Serialising it would publish the hash and tie the API's shape to the table's
 * shape, so a column rename would become a breaking API change.
 *
 * <p><b>What it returns:</b> the id, the email as stored, and the role - enough
 * for a client to show "welcome", and nothing that could be replayed or cracked.
 * The status is {@code 201 Created} with a {@code Location} header, because the
 * request created a resource and a client may want to fetch it later.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserAccountService accounts;
    private final LoginService logins;
    private final RefreshTokenService sessions;
    /** Shared key a service presents to get a token of its own (7.6). */
    private final String serviceKey;

    public AuthController(UserAccountService accounts,
                          LoginService logins,
                          RefreshTokenService sessions,
                          @Value("${exr.identity.service-key}") String serviceKey) {
        this.accounts = accounts;
        this.logins = logins;
        this.sessions = sessions;
        this.serviceKey = serviceKey;
    }

    @PostMapping("/register")
    public ResponseEntity<Registered> register(@RequestBody RegisterRequest request) {
        User user = accounts.register(request.email(), request.password());

        return ResponseEntity
                .created(URI.create("/api/users/" + user.getId()))
                .body(new Registered(user.getId(), user.getEmail(), user.getRole().name()));
    }

    /** What a client may send. No id, no role: the server decides those. */
    public record RegisterRequest(String email, String password) {
    }

    /**
     * Day 5.2: the door that returns a token.
     *
     * <p>{@code 200}, not {@code 201}: a login creates nothing on the server, so
     * "created" would be a lie. A refusal is {@code 401} from
     * {@code ApiExceptionHandler}, and it deliberately does not say whether the email
     * exists, the password was wrong, or the account is locked - that distinction is a
     * gift to anyone probing for valid addresses.
     *
     * <p>The token is returned in the <b>body</b>, not in a header, because the caller
     * is expected to store it and send it later as {@code Authorization: Bearer ...}.
     */
    @PostMapping("/login")
    public SessionResponse login(@RequestBody LoginRequest request) {
        LoginService.IssuedSession session = logins.login(request.email(), request.password());
        return SessionResponse.of(session);
    }

    /**
     * Day 5.2, the door the client uses all day without noticing: <b>trade the ticket for
     * a new pair</b>.
     *
     * <p>One endpoint, three outcomes that a caller cannot tell apart - unknown token,
     * replayed token, expired or revoked token - all {@code 401} with the same body, for
     * the same reason the login refusal hides its cause: an attacker learning "this token
     * existed once" is already useful.
     *
     * <p><b>Why the ticket travels in the body and not in a header.</b> It is not a bearer
     * credential for the API; it is a claim ticket for this one endpoint. Putting it in
     * {@code Authorization} would make it look like an access token and invite clients to
     * send it everywhere.
     *
     * <p>{@code 200}, because nothing is created that the client can address: the new
     * ticket replaces the old one, and the old one dies.
     */
    @PostMapping("/refresh")
    public SessionResponse refresh(@RequestBody RefreshRequest request) {
        RefreshTokenService.IssuedPair pair = sessions.refresh(request.refreshToken(), Instant.now());
        return new SessionResponse(pair.accessToken(), "Bearer", pair.accessTokenExpiresInSeconds(),
                pair.refreshToken(), pair.refreshTokenExpiresInSeconds());
    }

    public record LoginRequest(String email, String password) {
    }

    /**
     * Ends this session. The ticket says which family, so nothing else is needed.
     *
     * <p>{@code 204 No Content} for every input that parses - a real ticket, an expired
     * one, one already revoked, or a random string. That uniformity is the point: a
     * caller must not be able to use logout as a probe for which tokens exist. It also
     * makes the endpoint safe to retry, which matters because a client may lose the
     * connection after the server has already done the work.
     *
     * <p><b>What it deliberately does not do:</b> it does not touch the access token. That
     * token stays valid until it expires - a stateless token cannot be recalled, which is
     * exactly why its lifetime is fifteen minutes and why Day 5.5 exists.
     */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestBody RefreshRequest request) {
        sessions.logout(request.refreshToken(), Instant.now());
    }

    /** What the refresh door accepts: the ticket, and nothing else. */
    public record RefreshRequest(String refreshToken) {
    }

    /**
     * What a password login and a refresh both return: a short pass and a long ticket.
     *
     * <p>Kept separate from {@link TokenResponse} on purpose. A service token has no
     * ticket, so a shared record would carry a field that is always {@code null} - an API
     * that lies about its own shape.
     */
    public record SessionResponse(String accessToken, String tokenType, long expiresInSeconds,
                                  String refreshToken, long refreshTokenExpiresInSeconds) {

        static SessionResponse of(LoginService.IssuedSession session) {
            return new SessionResponse(session.accessToken(), "Bearer", session.accessTokenExpiresInSeconds(),
                    session.refreshToken(), session.refreshTokenExpiresInSeconds());
        }
    }

    /** {@code expiresInSeconds} lets a client refresh before the token dies, not after. */
    public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds) {
    }

    /** What a client gets back. No hash, ever. */
    public record Registered(UUID id, String email, String role) {
    }

    /**
     * Day 7.6, the second half: <b>a service proves it is itself</b>, then receives a
     * token that says so.
     *
     * <p>This is the client-credentials shape of OAuth2 in its smallest honest form:
     * one shared key in, one short-lived token out. No user is involved, which is the
     * point - a nightly purge or a webhook relay acts for nobody.
     *
     * <p><b>Two weaknesses stated rather than hidden.</b> (1) One symmetric key serves
     * every service, so it proves "some trusted client", not "catalog specifically"; a
     * per-service key table is the fix. (2) Rotation is manual - changing
     * {@code exr.identity.service-key} invalidates every caller at once, which is why a
     * real system moves this to an authorization server with per-client credentials and
     * overlap windows.
     *
     * <p><b>Why a wrong key is a {@code BadCredentialsException}.</b> It maps to the
     * same {@code 401 invalid-credentials} body as a failed login, so a caller guessing
     * keys learns nothing about what went wrong.
     */
    @PostMapping("/service-token")
    public TokenResponse serviceToken(@RequestHeader("X-Service-Key") String presentedKey,
                                      @RequestBody ServiceTokenRequest request) {
        if (!serviceKey.equals(presentedKey)) {
            throw new BadCredentialsException("The service key was rejected");
        }

        LoginService.IssuedToken issued = logins.issueServiceToken(request.serviceName());
        return new TokenResponse(issued.accessToken(), "Bearer", issued.expiresInSeconds());
    }

    /** Which service is asking. A registry would validate this; a shared key cannot. */
    public record ServiceTokenRequest(String serviceName) {
    }
}
