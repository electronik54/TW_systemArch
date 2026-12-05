package com.kodegravity.exr.catalog.infra;

import com.kodegravity.exr.common.security.RevokedSessionStore;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

/**
 * Day 5.5: the check that makes logout real.
 *
 * <p><b>What it costs.</b> One Redis lookup per authenticated request, because a JWT is
 * otherwise verified from its signature alone. That is the entire price of revocation,
 * and it is why the answer to "should every service do this?" is "only where a stolen
 * token is expensive".
 *
 * <p><b>Why a validator and not a filter.</b> It composes with the checks the decoder
 * already runs - signature, issuer, expiry, audience - so there is one place that
 * decides whether a token is acceptable, and a refusal looks like every other bad
 * token: {@code 401 invalid_token}. A separate filter would have to reconstruct that
 * decision and would drift from it.
 *
 * <p><b>Only a service token may arrive without a session.</b> A service token has no
 * {@code sid} and no session to end; it lives five minutes and is withdrawn by rotating
 * the shared key. Every other token came out of a login, so it must name its session - a
 * token that cannot be denied cannot be trusted, and accepting "no sid" from a user token
 * would leave it permanently outside the denylist (5.5d, rev 51).
 */
public class SessionRevocationValidator implements OAuth2TokenValidator<Jwt> {

    /** The claim the issuer stamps: the refresh-token family, i.e. the session. */
    public static final String SESSION_CLAIM = "sid";

    /** The one role that legitimately has no session: a token a service minted for itself. */
    public static final String SERVICE_ROLE = "ROLE_SERVICE";

    private final RevokedSessionStore revokedSessions;

    public SessionRevocationValidator(RevokedSessionStore revokedSessions) {
        this.revokedSessions = revokedSessions;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String sid = token.getClaimAsString(SESSION_CLAIM);

        if (sid == null || sid.isBlank()) {
            // A service token has no session to end, so it passes and Redis is never
            // asked. Any other token without a session never came from a login, so
            // nothing could ever deny it - refuse it instead of trusting it forever.
            return isServiceToken(token)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                            "invalid_token",
                            "This token carries no session; only a service token may omit one",
                            null));
        }

        UUID sessionId;
        try {
            sessionId = UUID.fromString(sid);
        } catch (IllegalArgumentException ex) {
            // A claim we cannot read is a claim we cannot clear, so refuse rather than
            // guess - but say which claim, or an operator is left guessing.
            return OAuth2TokenValidatorResult.failure(new OAuth2Error(
                    "invalid_token", "This token carries a malformed session id", null));
        }

        return revokedSessions.isRevoked(sessionId)
                ? OAuth2TokenValidatorResult.failure(new OAuth2Error(
                        "invalid_token",
                        "This session has ended; sign in again",
                        null))
                : OAuth2TokenValidatorResult.success();
    }

    /** Reads the same one-element {@code roles} claim the issuer writes. */
    private static boolean isServiceToken(Jwt token) {
        List<String> roles = token.getClaimAsStringList("roles");
        return roles != null && roles.contains(SERVICE_ROLE);
    }
}
