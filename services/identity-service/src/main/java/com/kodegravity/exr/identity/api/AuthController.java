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
 * The doors: register, login, refresh, logout, service-token.
 *
 * <p>Deliberately thin - JSON in, one service call, status code out. No hashing, no validation,
 * no repository. Responses are records, never the {@link User} entity: an entity carries the
 * password hash and would tie the API's shape to the table's.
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

    /** 201 with a {@code Location} header: the request created a user a client may fetch later. */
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
     * 200, not 201: a login creates nothing. A refusal is a 401 that never says whether the email
     * exists, the password was wrong, or the account is locked - that difference is a gift to
     * anyone probing for valid addresses. The token travels in the body, because the client stores
     * it and sends it later as {@code Authorization: Bearer ...}.
     */
    @PostMapping("/login")
    public SessionResponse login(@RequestBody LoginRequest request) {
        LoginService.IssuedSession session = logins.login(request.email(), request.password());
        return SessionResponse.of(session);
    }

    /**
     * Trades the ticket for a new pair. Unknown, replayed, expired and revoked tickets answer the
     * same 401, because "this token existed once" is already useful to an attacker. The ticket
     * travels in the body, not a header: it is a claim ticket for this endpoint, not a bearer
     * credential for the API. 200, because nothing addressable is created - the new ticket
     * replaces the old one.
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
     * Ends this session; the ticket names the family, so nothing else is needed. 204 for every
     * input that parses - real, expired, already revoked or garbage - so logout cannot probe which
     * tokens exist, and a client may retry after a dropped connection. It leaves the access token
     * alone: a stateless token cannot be recalled, which is why its lifetime is short and why 5.5
     * exists.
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
     * What login and refresh both return: a short pass and a long ticket. Kept separate from
     * {@link TokenResponse} because a service token has no ticket, and a shared record would carry
     * a field that is always {@code null}.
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
     * Day 7.6, the second half: a service proves it is itself and receives a token that says so -
     * client-credentials in its smallest honest form, with no user involved.
     *
     * <p>Two weaknesses stated rather than hidden: one symmetric key serves every service, so it
     * proves "some trusted client", not "catalog specifically"; and rotation is manual, so changing
     * {@code exr.identity.service-key} locks out every caller at once. A wrong key answers the same
     * 401 body as a failed login, so guessing learns nothing.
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
