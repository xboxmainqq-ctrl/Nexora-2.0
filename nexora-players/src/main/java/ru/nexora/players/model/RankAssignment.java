package ru.nexora.players.model;

import java.time.Instant;
import java.util.UUID;

/** Persistent rank assignment; expiresAt is null for a permanent rank. */
public record RankAssignment(UUID playerId, String rankKey, Instant expiresAt, String assignedBy) {
    public boolean expired(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }
}
