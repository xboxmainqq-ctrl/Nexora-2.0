package ru.nexora.players.storage;

import ru.nexora.api.database.DatabaseService;
import ru.nexora.players.model.RankAssignment;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Async SQLite persistence for player rank assignments. */
public final class RankRepository {
    private final DatabaseService database;
    public RankRepository(DatabaseService database) { this.database = database; }

    public CompletableFuture<Optional<RankAssignment>> find(UUID playerId) {
        CompletableFuture<Optional<RankAssignment>> result = new CompletableFuture<>();
        database.execute(connection -> {
            try (PreparedStatement query = connection.prepareStatement(
                    "SELECT rank_key, expires_at, assigned_by FROM nx_player_ranks WHERE player_uuid = ?")) {
                query.setString(1, playerId.toString());
                try (ResultSet rs = query.executeQuery()) {
                    if (!rs.next()) { result.complete(Optional.empty()); return; }
                    String expires = rs.getString("expires_at");
                    RankAssignment assignment = new RankAssignment(playerId, rs.getString("rank_key"),
                            expires == null ? null : Instant.parse(expires), rs.getString("assigned_by"));
                    if (assignment.expired(Instant.now())) {
                        try (PreparedStatement delete = connection.prepareStatement(
                                "DELETE FROM nx_player_ranks WHERE player_uuid = ?")) {
                            delete.setString(1, playerId.toString()); delete.executeUpdate();
                        }
                        result.complete(Optional.empty());
                    } else result.complete(Optional.of(assignment));
                }
            }
        }).exceptionally(error -> { result.completeExceptionally(error); return null; });
        return result;
    }

    public CompletableFuture<Void> assign(UUID playerId, String rankKey, Instant expiresAt, String assignedBy) {
        return database.execute(connection -> {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO nx_player_ranks(player_uuid, rank_key, expires_at, assigned_by, updated_at)
                    VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)
                    ON CONFLICT(player_uuid) DO UPDATE SET rank_key=excluded.rank_key,
                    expires_at=excluded.expires_at, assigned_by=excluded.assigned_by,
                    updated_at=CURRENT_TIMESTAMP
                    """)) {
                statement.setString(1, playerId.toString());
                statement.setString(2, rankKey);
                statement.setString(3, expiresAt == null ? null : expiresAt.toString());
                statement.setString(4, assignedBy);
                statement.executeUpdate();
            }
        });
    }

    public CompletableFuture<Void> remove(UUID playerId) {
        return database.execute(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM nx_player_ranks WHERE player_uuid = ?")) {
                statement.setString(1, playerId.toString()); statement.executeUpdate();
            }
        });
    }
}
