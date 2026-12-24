package ru.nexora.players.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable persisted player statistics and economy snapshot. */
public record PlayerProfile(
        UUID uuid,
        String lastKnownName,
        long balance,
        long kills,
        long deaths,
        Instant firstSeen,
        Instant lastSeen
) {
    public PlayerProfile {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(lastKnownName, "lastKnownName");
        Objects.requireNonNull(firstSeen, "firstSeen");
        Objects.requireNonNull(lastSeen, "lastSeen");
        if (balance < 0 || kills < 0 || deaths < 0) {
            throw new IllegalArgumentException("Profile values cannot be negative");
        }
    }
}
