package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.identity.domain.UserRole;
import com.kodegravity.exr.identity.infra.TokenProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Mints the tokens every other service trusts: a short pass for a user, a shorter one for a service.
 *
 * <p>Header and payload are base64url - <b>encoding, not encryption</b> - so anyone holding the token
 * can read every claim; the signature is what nobody can forge, which is why a service can trust the
 * payload without asking identity. The claims: {@code sub} is the user <b>id</b> (an email can be
 * changed), {@code roles} is what Spring's authorization reads, {@code iss}/{@code aud} say who minted
 * it and who may accept it, {@code exp} is the only defence a stolen token has, {@code jti} lets one
 * token be denied alone, and {@code sid} names the session so a logout can kill it.
 *
 * <p>The encoder is injected so this class has no opinion about algorithm or key: a shared HMAC secret
 * today, RSA the day a service outside our deployment must verify.
 */
public class TokenService {

    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;
    // Values come from application.yml via exr.identity.tokens; this class only reads them.
    private final TokenProperties properties;

    public TokenService(JwtEncoder encoder, String issuer, String audience, TokenProperties properties) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.audience = audience;
        this.properties = properties;
    }

    /** What the caller is told the pass lasts - the same value stamped into {@code exp}. */
    public Duration accessTokenTtl() {
        return properties.access();
    }

    /** Same for a service token: short, because it is used on the next call and never cached. */
    public Duration serviceTokenTtl() {
        return properties.service();
    }

    /**
     * Builds the claims and signs them. Returns the compact string a client sends back
     * as {@code Authorization: Bearer <token>}.
     *
     * @param sessionId the refresh-token family this token belongs to (Day 5.5) - never
     *                  null. A user token always names its session, because a token that
     *                  nothing can deny is exactly what the resource server now refuses.
     *                  Service tokens are minted by {@link #issueServiceToken(String)}.
     */
    public String issueUserAccessToken(UUID userId, String email, UserRole role, UUID sessionId) {
        Instant now = Instant.now();

        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(accessTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("email", email)
                .claim("roles", List.of("ROLE_" + role.name()))
                .claim("sid", Objects.requireNonNull(sessionId, "a user token must name its session")
                        .toString());

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return sign(header, claims.build());
    }

    /**
     * A token that identifies a <b>service</b>, not a person (7.6) - for work that belongs to nobody:
     * a nightly purge, a webhook relay, a call between two services.
     *
     * <p>It carries {@code sub} = the service's name and {@code roles} = {@code ROLE_SERVICE}, nothing
     * more: least privilege in one line. A receiver asking for {@code hasRole('ADMIN')} refuses it, and
     * that is the point. It also has no {@code sid}, so it can never be revoked early - which is why
     * it is short-lived.
     */
    public String issueServiceToken(String serviceName) {
        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .subject(serviceName)
                .issuedAt(now)
                .expiresAt(now.plus(serviceTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("roles", List.of("ROLE_SERVICE"))
                .build();

        return sign(JwsHeader.with(MacAlgorithm.HS256).build(), claims);
    }

    /** One place that signs, so the algorithm choice is made once. */
    private String sign(JwsHeader header, JwtClaimsSet claims) {
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
