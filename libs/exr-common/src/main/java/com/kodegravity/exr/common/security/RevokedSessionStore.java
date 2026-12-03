package com.kodegravity.exr.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

/**
 * Day 5.5: the one list a stateless token can be on.
 *
 * <p><b>The problem this closes.</b> An access token is verified from its signature
 * alone, so nothing can un-issue it: logout revokes the refresh chain and the current
 * access token keeps working until {@code exp}. The gap is bounded by the token's
 * lifetime, and this class is how you make that bound irrelevant for the sessions you
 * care about - at the price of one lookup per request.
 *
 * <p><b>Why a key per session and not per token.</b> The logout request carries a
 * refresh token, and the server derives the family from it: the family <em>is</em> the
 * session. One key kills every access token minted for it, however many rotations
 * happened, and the client never has to send the token it is giving up.
 *
 * <p><b>Why Redis and not a table.</b> The entry must disappear when the window closes,
 * and Redis expires keys itself - no purge job, no growth, no index. Losing an entry
 * costs at most one more token lifetime of access, which is the state the system was in
 * before this class existed. That makes it a cache, which is why it may fail open.
 *
 * <p><b>Fail-open, stated honestly.</b> If Redis is unreachable, {@link #isRevoked}
 * answers "not revoked" and logs a warning. The alternative - refusing every request
 * when a cache is down - turns a degraded dependency into a total outage, and the
 * tokens still expire on their own. Set {@code exr.security.revocation.fail-open=false}
 * where that trade is wrong (it rarely is).
 */
public class RevokedSessionStore {

    private static final Logger log = LoggerFactory.getLogger(RevokedSessionStore.class);

    /**
     * Namespaced so a shared Redis cannot collide with the cache keys of Day 9, and
     * readable in {@code redis-cli}: {@code exr:revoked:sid:<uuid>}.
     */
    static final String KEY_PREFIX = "exr:revoked:sid:";

    private final StringRedisTemplate redis;
    private final Duration ttl;
    private final boolean failOpen;

    /**
     * @param redis    may be {@code null} when the service has no Redis configured; the
     *                 store then behaves as "nothing is ever revoked" instead of failing
     *                 at startup
     * @param ttl      how long an entry lives. Must be at least the access token's
     *                 lifetime, or a token could outlive the entry that denies it
     * @param failOpen what to answer when Redis throws
     */
    public RevokedSessionStore(StringRedisTemplate redis, Duration ttl, boolean failOpen) {
        this.redis = redis;
        this.ttl = ttl;
        this.failOpen = failOpen;
    }

    /**
     * Marks a session dead. Called on logout and on a detected replay.
     *
     * <p>Never throws: the database revocation has already committed, and a client that
     * asked to log out must not receive a 500 because a cache was down.
     */
    public void revoke(UUID sessionId) {
        if (redis == null || sessionId == null) {
            return;
        }
        try {
            redis.opsForValue().set(key(sessionId), "1", ttl);
            log.info("session {} revoked for {} (access tokens minted for it are now refused)",
                    sessionId, ttl);
        } catch (RuntimeException ex) {
            // Loud on purpose: this is the one failure that silently reopens the window.
            log.warn("could not revoke session {} - its access tokens will live until they expire",
                    sessionId, ex);
        }
    }

    /**
     * @return true when this session has been revoked and its access tokens must be
     *         refused. Any token without a session (a service token) never reaches here.
     */
    public boolean isRevoked(UUID sessionId) {
        if (redis == null || sessionId == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(key(sessionId)));
        } catch (RuntimeException ex) {
            log.warn("revocation check failed for session {} - answering {}",
                    sessionId, failOpen ? "not revoked (fail-open)" : "revoked (fail-closed)", ex);
            return !failOpen;
        }
    }

    static String key(UUID sessionId) {
        return KEY_PREFIX + sessionId;
    }
}
