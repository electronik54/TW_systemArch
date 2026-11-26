package com.kodegravity.exr.identity.infra;

import com.kodegravity.exr.identity.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The three statements the refresh flow needs, and no more.
 *
 * <p><b>Why the two writes are {@code @Query} instead of "load, change, save".</b> A
 * load-change-save cycle is a read followed by a write, which is two statements and a
 * gap between them. Two requests can both read {@code used_at = null}, both decide they
 * won, and both rotate - the classic lost update, with a stolen token as the prize.
 * A single conditional {@code UPDATE} closes the gap inside the database: the row is
 * claimed by whoever's statement sets it first, and the loser learns the truth from the
 * <b>affected-row count</b> - {@code 0}.
 *
 * <p><b>The trap this file documents.</b> A bulk {@code UPDATE} does not go through the
 * persistence context. Hibernate writes the row and leaves any loaded copy in memory
 * untouched, so a later read in the same transaction can hand back an entity that still
 * says {@code used_at = null}. That is why both methods carry
 * {@code clearAutomatically = true} (drop the stale copies after the update) and
 * {@code flushAutomatically = true} (push pending changes first, so the update sees
 * them). Without those flags the code works in a test with one request and breaks under
 * concurrency, which is the worst way to learn it.
 */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /**
     * The lookup of the whole flow: one hash in, one row out. Backed by
     * {@code refresh_tokens_hash_uk}, so it is a single index scan and it cannot return
     * two rows.
     */
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /**
     * Claims a token for rotation: marks it spent, records its successor, and touches
     * {@code updated_at} - all in one statement.
     *
     * <p>{@code and t.usedAt is null} is the whole concurrency guard. The first caller
     * gets {@code 1}; every other caller with the same token gets {@code 0}, which is
     * exactly the replay signal. No lock, no retry, no version column.
     *
     * @return 1 if this call spent the token, 0 if somebody already had
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.usedAt = :now,
                   t.replacedBy = :replacementId,
                   t.updatedAt = :now
             where t.id = :id
               and t.usedAt is null
            """)
    int claimForRotation(@Param("id") UUID id,
                         @Param("replacementId") UUID replacementId,
                         @Param("now") Instant now);

    /**
     * Kills every token descended from one login. This is the response to a replay, and
     * it is the reason {@code family_id} exists: the thief and the real client are both
     * somewhere in this chain, so the only safe move is to end the chain.
     *
     * <p>Scoped by family, never by user: the same person's other devices hold other
     * families and must keep working. {@code and t.revokedAt is null} keeps it
     * idempotent and stops {@code updated_at} from moving on rows already dead.
     *
     * @return how many rows were still alive and are now revoked - useful in a log line
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.revokedAt = :now,
                   t.updatedAt = :now
             where t.familyId = :familyId
               and t.revokedAt is null
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);
}
