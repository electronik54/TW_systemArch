package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.identity.domain.RefreshToken;
import com.kodegravity.exr.identity.domain.User;
import com.kodegravity.exr.identity.infra.RefreshTokenRepository;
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
     * Absolute, not sliding. An endlessly renewable credential is a password that never
     * changes, and the user would never be asked to prove anything again.
     */
    public static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(30);

    /** 32 random bytes = 256 bits. Guessing one is not a threat model, it is arithmetic. */
    private static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository tokens;
    private final TokenService accessTokens;

    public RefreshTokenService(RefreshTokenRepository tokens, TokenService accessTokens) {
        this.tokens = tokens;
        this.accessTokens = accessTokens;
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
            tokens.revokeFamily(token.getFamilyId(), now);
            throw new BadCredentialsException("Refresh token replayed");
        }

        if (token.getRevokedAt() != null || !token.isUsable(now)) {
            throw new BadCredentialsException("Refresh token is no longer valid");
        }

        UUID replacementId = UUID.randomUUID();
        String newRawToken = randomToken();

        int claimed = tokens.claimForRotation(token.getId(), replacementId, now);
        if (claimed == 0) {
            tokens.revokeFamily(token.getFamilyId(), now);
            throw new BadCredentialsException("Refresh token replayed");
        }

        User user = token.getUser();
        RefreshToken replacement = new RefreshToken(
                replacementId, user, sha256(newRawToken), token.getFamilyId(), now.plus(REFRESH_TOKEN_TTL));
        tokens.save(replacement);

        String accessToken = accessTokens.issueAccessToken(user.getId(), user.getEmail(), user.getRole());

        return new IssuedPair(accessToken, TokenService.ACCESS_TOKEN_TTL.toSeconds(),
                newRawToken, REFRESH_TOKEN_TTL.toSeconds());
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
    public String openSessionFor(User user, Instant now) {
        String rawToken = randomToken();

        tokens.save(new RefreshToken(
                UUID.randomUUID(), user, sha256(rawToken), UUID.randomUUID(), now.plus(REFRESH_TOKEN_TTL)));

        return rawToken;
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
