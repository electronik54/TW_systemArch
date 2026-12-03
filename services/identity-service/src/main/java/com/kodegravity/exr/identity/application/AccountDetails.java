package com.kodegravity.exr.identity.application;

import java.time.Instant;
import java.util.UUID;

/**
 * What {@code GET /api/users/me} returns: the account as it is <b>now</b>, read from the
 * database rather than from token claims, so a lock or a rename shows up immediately.
 *
 * <p>A record, not the {@code User} entity - the same reason the register endpoint uses
 * one: an entity carries the password hash and the row version, and serialising it would
 * make a column rename a breaking API change.
 */
public record AccountDetails(UUID id, String email, String role, String status, Instant createdAt) { }
