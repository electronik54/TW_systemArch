package com.kodegravity.exr.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One refresh token: the long-lived credential that a JWT deliberately cannot be.
 *
 * <p><b>Why this class holds a hash and not a token.</b> The value the client keeps
 * is random 256 bits; what reaches the database is {@code sha256} of it. If the table
 * leaks, the attacker owns digests, not sessions. No salt is used, and that is not an
 * oversight: a salt defends against precomputed tables of <em>guessable</em> inputs,
 * and there is no dictionary of random 32-byte strings.
 *
 * <p><b>Three states, and the difference matters.</b>
 * <ul>
 *   <li><b>live</b> - not revoked, not used, not expired: the only state that may be
 *       exchanged for a new pair;</li>
 *   <li><b>used</b> - spent by a rotation. If one arrives again, a copy of it exists,
 *       and the whole family is revoked;</li>
 *   <li><b>revoked</b> - killed on purpose: logout, a detected replay, or an admin.</li>
 * </ul>
 * Because "spent" and "killed" are separate columns, an incident review can tell a
 * normal rotation from an attack without inferring it from timestamps.
 *
 * <p><b>Why the rotation is a conditional UPDATE, not a version check.</b> Two
 * requests arriving with the same token must not both rotate it. Hibernate's
 * {@code @Version} would need a read, a change and a flush; the repository instead
 * runs {@code update ... set used_at = now() where token_hash = ? and used_at is
 * null} and reads the affected-row count. One row means this request won the race and
 * may mint the replacement; zero rows means somebody already spent that token, which
 * <em>is</em> the replay signal. The database decides, once, atomically.
 *
 * <p><b>What is intentionally absent:</b> the plaintext token, any caching of it, and
 * any {@code toString} that would print the hash - a hash in a log file is a hash an
 * attacker can work on offline, exactly as with passwords.
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Whose session this is. {@code LAZY} because the refresh flow needs the row only
     * to read the role for the new access token; nothing else walks this link.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** SHA-256 hex of the opaque token. The uniqueness rule lives in the database. */
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    /**
     * The session this token belongs to. Every rotation copies it, so revoking a
     * family ends one device's chain and leaves the user's other devices working.
     */
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Absolute expiry: activity does not extend it. */
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    /** Set when the token is spent by a rotation; null means never used. */
    @Column(name = "used_at")
    private Instant usedAt;

    /**
     * A trail, kept as a bare {@code UUID} rather than an association: nobody
     * navigates from a token to its successor in a request path, and a self-join
     * would make every rotation load two rows instead of one.
     */
    @Column(name = "replaced_by")
    private UUID replacedBy;

    /** Set when the family is killed, or on logout. Distinct from {@link #usedAt}. */
    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate only. */
    protected RefreshToken() {
    }

    public RefreshToken(UUID id, User user, String tokenHash, UUID familyId, Instant expiresAt) {
        this.id = id;
        this.user = user;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
    }

    /**
     * May this be exchanged right now? Three conditions. The order in which a caller
     * checks them decides the answer: an already-used token must be reported as a
     * <em>replay</em> before it is reported as expired, because "expired" would hide
     * the theft.
     */
    public boolean isUsable(Instant now) {
        return revokedAt == null && usedAt == null && expiresAt.isAfter(now);
    }

    /** True when this token was already spent - the only signal a replay gives us. */
    public boolean wasAlreadyUsed() {
        return usedAt != null;
    }

    /**
     * Marks the token spent and points at its replacement, in memory. The value that
     * actually decides a race is the affected-row count of the conditional UPDATE in
     * the repository; this method only describes the state afterwards.
     */
    public void markUsed(Instant now, UUID replacementId) {
        this.usedAt = now;
        this.replacedBy = replacementId;
    }

    /** Idempotent: revocation is a state, not an event, so revoking twice is harmless. */
    public void revoke(Instant now) {
        if (this.revokedAt == null) {
            this.revokedAt = now;
        }
    }

    /** Stamped by us: V3 declares defaults but creates no trigger. */
    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public UUID getReplacedBy() {
        return replacedBy;
    }

    /**
     * Deliberately shallow. The hash is never printed, for the same reason a password
     * hash is never printed: a log line is a copy, and a copy lives far longer than
     * the token it describes.
     */
    @Override
    public String toString() {
        return "RefreshToken[id=" + id + ", family=" + familyId + ", expiresAt=" + expiresAt + "]";
    }
}
