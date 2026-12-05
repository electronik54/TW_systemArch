package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.identity.domain.RefreshToken;
import com.kodegravity.exr.identity.domain.User;
import com.kodegravity.exr.identity.domain.UserRole;
import com.kodegravity.exr.identity.infra.RefreshTokenRepository;
import com.kodegravity.exr.identity.infra.TokenProperties;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Exchanges a refresh token for a new pair, and decides when a session ends.
 *
 * <p><b>The order of the five checks is the security.</b> Every one of them ends in the
 * same {@code 401}, so a caller learns nothing - but the service must test them in a
 * fixed sequence, because two of them are also <em>actions</em>:
 * <ol>
 *   <li><b>no such token</b> - nothing to do, refuse;</li>
 *   <li><b>already used</b> - a copy exists: <b>revoke the family</b>, then refuse. This
 *       is checked before expiry on purpose; an expired-but-used token reported as
 *       "expired" would hide the theft and leave the thief's successor alive;</li>
 *   <li><b>revoked</b> - logged out, or already killed by an earlier replay;</li>
 *   <li><b>expired</b> - 30 days is 30 days, whatever the activity;</li>
 *   <li><b>the claim returns 0</b> - the row was spent between the read and the write,
 *       which is the same event as (2) arriving a millisecond later.</li>
 * </ol>
 *
 * <p><b>Why this method is transactional.</b> Steps 5 and 6 are two writes that must
 * both land: the old row marked spent and its successor inserted. Without one
 * transaction, a crash between them would leave a spent ticket and no replacement -
 * every later refresh refused, which is a logout nobody asked for.
 */
@Service
public class RefreshTokenService {

    /**
     * Absolute, not sliding: an endlessly renewable credential is a password that never changes, and
     * the user would never be asked to prove anything again. The value comes from application.yml.
     */
    public Duration refreshTokenTtl() {
        return properties.refresh();
    }

    /** 32 random bytes = 256 bits. Guessing one is not a threat model, it is arithmetic. */
    private static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository tokens;
    private final RefreshTokenRevoker revoker;
    private final TokenService accessTokens;
    private final TokenProperties properties;

    public RefreshTokenService(RefreshTokenRepository tokens,
                               RefreshTokenRevoker revoker,
                               TokenService accessTokens,
                               TokenProperties properties) {
        this.tokens = tokens;
        this.revoker = revoker;
        this.accessTokens = accessTokens;
        this.properties = properties;
    }

    /**
     * One refresh request: rotate, or refuse.
     *
     * @param presentedToken the raw value the client holds; hashed here and never stored
     * @param now            passed in so a test can move the clock without sleeping
     * @throws BadCredentialsException for all five refusals, deliberately indistinguishable
     */
    @Transactional
    public IssuedPair refresh(String presentedToken, Instant now) {
        String hash = sha256(presentedToken);

        RefreshToken token = tokens.findByTokenHash(hash)
                .orElseThrow(() -> new BadCredentialsException("Unknown refresh token"));

        if (token.wasAlreadyUsed()) {
            // REQUIRES_NEW, not this transaction: the 401 below rolls this method's
            // transaction back, so a revocation made in it would be undone a millisecond
            // after it was written. RefreshTokenRevoker commits on its own.
            revoker.revokeFamily(token.getFamilyId(), now);
            throw new BadCredentialsException("Refresh token replayed");
        }

        if (token.getRevokedAt() != null || !token.isUsable(now)) {
            throw new BadCredentialsException("Refresh token is no longer valid");
        }

        UUID replacementId = UUID.randomUUID();
        String newRawToken = randomToken();

        // Read what the successor needs BEFORE the claim. claimForRotation runs a bulk
        // UPDATE with `clearAutomatically = true`, which empties the persistence context
        // - and `token.getUser()` is a LAZY proxy. Asking it for anything that needs the
        // row after that point throws LazyInitializationException: no session, no load.
        // Touching the three values here initialises the proxy while it is still managed.
        User user = token.getUser();
        UUID userId = user.getId();
        String email = user.getEmail();
        UserRole role = user.getRole();
        UUID familyId = token.getFamilyId();

        RefreshToken replacement = new RefreshToken(
                replacementId, user, sha256(newRawToken), familyId, now.plus(refreshTokenTtl()));
        // The successor is written BEFORE the row that points at it. `replaced_by` is a
        // foreign key, and Postgres checks it at statement time, not at commit - so
        // "spend the old token and aim it at the new one" fails while the new row does not
        // exist ("violates foreign key constraint refresh_tokens_replaced_by_fkey").
        // The order is safe because both writes share one transaction: a failed claim
        // throws, and the rollback takes this INSERT with it.
        tokens.save(replacement);

        int claimed = tokens.claimForRotation(token.getId(), replacementId, now);
        if (claimed == 0) {
            revoker.revokeFamily(familyId, now);
            throw new BadCredentialsException("Refresh token replayed");
        }

        String accessToken = accessTokens.issueUserAccessToken(userId, email, role, familyId);

        return new IssuedPair(accessToken, accessTokens.accessTokenTtl().toSeconds(),
                newRawToken, refreshTokenTtl().toSeconds());
    }

    /**
     * Ends one session: the ticket identifies the family, and the family is revoked.
     *
     * <p><b>Why the client sends a ticket and not a family id.</b> A family id is not a
     * secret - it travels in nothing, but it is guessable arithmetic away from any other
     * uuid the client has seen. If logout accepted one, any user could end another
     * user's session by naming it. The ticket is the credential, so the ticket is what
     * the server is told, and the family is <em>derived</em>: hash it, find the row, read
     * the family from the row.
     *
     * <p><b>Why it revokes instead of deleting.</b> A deleted row makes a later replay
     * indistinguishable from a token that never existed; a revoked row keeps the trail
     * and lets an operator answer "did the user end this session, or did we kill it?".
     *
     * <p><b>Why it answers the same thing for every input.</b> Unknown token, expired
     * token, already-revoked token, correct token - all {@code 204}. Logout is
     * idempotent, and a client that could tell "this token existed" from "it did not"
     * would have an oracle for guessing tokens.
     *
     * <p>No {@code @Transactional} here on purpose: the lookup is one read and the kill
     * is a separate committed transaction owned by {@link RefreshTokenRevoker}. There is
     * no unit of work that both must belong to.
     */
    public void logout(String presentedToken, Instant now) {
        tokens.findByTokenHash(sha256(presentedToken))
                .ifPresent(token -> revoker.revokeFamily(token.getFamilyId(), now));
    }

    /**
     * Starts a session: called by the login path, once the password has been accepted.
     *
     * <p>A <b>new</b> {@code family_id} here is what makes two devices two sessions. The
     * caller gets the raw token; the database gets only its hash, so this method is the
     * single point where the plaintext exists, and it exists for the length of one
     * return statement.
     */
    @Transactional
    public OpenedSession openSessionFor(User user, Instant now) {
        String rawToken = randomToken();

        // Day 5.5: the caller needs the family id, because it goes into the access
        // token as `sid`. Handing it back here keeps one source of truth: the session
        // is created first, and its id is then stamped into every pass minted for it.
        UUID familyId = UUID.randomUUID();

        tokens.save(new RefreshToken(
                UUID.randomUUID(), user, sha256(rawToken), familyId, now.plus(refreshTokenTtl())));

        return new OpenedSession(rawToken, familyId);
    }

    /** What a new session yields: the ticket to hand the client, and the session id. */
    public record OpenedSession(String refreshToken, UUID familyId) {
    }

    /** What the client receives: a pass, and the ticket that replaces it later. */
    public record IssuedPair(String accessToken, long accessTokenExpiresInSeconds,
                             String refreshToken, long refreshTokenExpiresInSeconds) {
    }

    /**
     * A token nobody can predict. {@code SecureRandom}, not {@code Random}: the latter is
     * a linear formula, and a few observed outputs reveal the rest of the sequence.
     */
    private static String randomToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * SHA-256, hex, 64 characters - the only form that reaches the database.
     *
     * <p>No salt and no slow KDF, and the difference from a password is worth stating:
     * a password is guessable, so it needs a slow hash to make each guess expensive. A
     * 256-bit random value has no dictionary, so the cost of a fast hash is irrelevant
     * and the benefit - a lookup that stays one index scan - is exactly what the refresh
     * endpoint needs.
     */
    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JVM spec", impossible);
        }
    }
}
