package com.kodegravity.exr.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

/**
 * The list a cancelled session is on, kept in Redis: one key per session, expired by Redis itself.
 *
 * <p>A stateless token cannot be un-issued, so logout must be recorded where every service can
 * see it - identity writes the key, catalog checks it on each request. One key per session, not
 * per token: it kills every access token minted for that session, and the client never has to
 * hand over the token it is giving up.
 */
public class RevokedSessionStore {

    private static final Logger log = LoggerFactory.getLogger(RevokedSessionStore.class);

    /**
     * Key shape in Redis: {@code exr:revoked:sid:<uuid>}. The prefix keeps these apart from the
     * cache keys of Day 9 and stays readable in {@code redis-cli}.
     */
    static final String KEY_PREFIX = "exr:revoked:sid:";

    // Null when the service has no Redis configured: the store then answers "nothing revoked".
    private final StringRedisTemplate redis;
    // How long a marker lives in Redis. Must be at least the access token's lifetime, or a
    // revoked token outlives the marker that denies it (identity derives it: access + slack).
    private final Duration ttl;
    // Answer when Redis throws: true = let the request through, because Redis is only a cache.
    private final boolean failOpen;

    public RevokedSessionStore(StringRedisTemplate redis, Duration ttl, boolean failOpen) {
        this.redis = redis;
        this.ttl = ttl;
        this.failOpen = failOpen;
    }

    /**
     * Marks a session dead in Redis. Called on logout and on a detected replay. Never throws:
     * the database revocation has already committed, and a failed cache write must not turn a
     * logout into a 500.
     */
    public void revoke(UUID sessionId) {
        if (redis == null || sessionId == null) {
            return;
        }
        try {
            // The value "1" carries no meaning; the key's existence is the whole message.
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
     * @return true when Redis holds a marker for this session, so its access tokens must be
     *         refused. A service token carries no session id and never reaches here.
     */
    public boolean isRevoked(UUID sessionId) {
        if (redis == null || sessionId == null) {
            return false;
        }
        try {
            // Absent key = valid session: this is a denylist, not an allowlist.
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
