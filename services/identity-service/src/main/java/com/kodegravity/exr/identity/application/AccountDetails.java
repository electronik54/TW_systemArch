package com.kodegravity.exr.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * What {@code GET /api/users/me} returns: the account as it is now, read from the database rather
 * than from token claims, so a lock or a rename shows up immediately.
 *
 * <p>A record and not the {@code User} entity, for the same reason the register endpoint uses one:
 * an entity carries the password hash and the row version.
 */
public record AccountDetails(UUID id, String email, String role, String status, Instant createdAt) { }
