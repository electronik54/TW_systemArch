package com.kodegravity.exr.identity.application;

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

    public RefreshTokenRevoker(RefreshTokenRepository tokens) {
        this.tokens = tokens;
    }

    /**
     * Revokes every live token in the family and commits, whatever the caller does next.
     *
     * @return how many rows were still alive - a useful number for a log line, because
     *         "0" means the family was already dead and this was a late duplicate
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int revokeFamily(UUID familyId, Instant now) {
        return tokens.revokeFamily(familyId, now);
    }
}
