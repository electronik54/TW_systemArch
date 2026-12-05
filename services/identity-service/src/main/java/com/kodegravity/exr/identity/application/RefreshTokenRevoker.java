package com.kodegravity.exr.identity.application;

import com.kodegravity.exr.common.security.RevokedSessionStore;
import com.kodegravity.exr.identity.infra.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Kills a token family in a transaction of its own.
 *
 * <p><b>Why this is a separate bean, and why REQUIRES_NEW.</b> The caller is
 * {@link RefreshTokenService#refresh}, which kills the family and then throws
 * {@code BadCredentialsException} to answer 401. That exception is a runtime exception,
 * so Spring marks the caller's transaction rollback-only - and a {@code revokeFamily}
 * executed inside it is undone a millisecond later. The first run of this project's
 * replay test showed exactly that: the 401 arrived, and every row still had
 * {@code revoked_at = null}. The write that must outlive the refusal therefore needs its
 * own transaction, which is what {@code REQUIRES_NEW} opens.
 *
 * <p>This is the same reasoning as {@code ImportAuditService} on Day 2.7 - the audit row
 * had to survive a failed import, so it committed separately. A rule learned once is a
 * rule you can reuse; the shape of the problem is identical.
 *
 * <p><b>What it costs:</b> a second pooled connection for the duration of one commit,
 * while the caller's transaction is suspended. Identity's pool is five connections, so a
 * burst of replayed tokens can hold ten connections in total - acceptable for a path that
 * should be rare, and a reason to keep the pool honest rather than enormous.
 */
@Service
public class RefreshTokenRevoker {

    private final RefreshTokenRepository tokens;
    private final RevokedSessionStore revokedSessions;

    public RefreshTokenRevoker(RefreshTokenRepository tokens, RevokedSessionStore revokedSessions) {
        this.tokens = tokens;
        this.revokedSessions = revokedSessions;
    }

    /**
     * Revokes every live token in the family and commits, whatever the caller does next.
     *
     * <p>Day 5.5 adds the second half: the family id is also written to Redis, which is
     * what denies the <b>access</b> tokens already minted for this session. Without it,
     * logout ends the ability to get a new pass and leaves the current one working for
     * its full fifteen minutes.
     *
     * <p><b>Why here and not in the callers.</b> This is the single chokepoint both
     * endings share - a logout and a detected replay - so the denylist cannot be
     * forgotten on one of them. The Redis write is not transactional with the SQL one:
     * if it fails, the refresh tokens are still dead and the store logs a warning; the
     * window reopens for at most one token lifetime, which is the honest bound.
     *
     * @return how many rows were still alive - a useful number for a log line, because
     *         "0" means the family was already dead and this was a late duplicate
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeFamily(UUID familyId, Instant now) {
        int alive = tokens.revokeFamily(familyId, now);
        revokedSessions.revoke(familyId);
        return alive;
    }
}
