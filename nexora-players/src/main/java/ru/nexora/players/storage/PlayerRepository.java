package ru.nexora.players.storage;

import ru.nexora.api.database.DatabaseService;
import ru.nexora.players.model.PlayerProfile;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Asynchronous SQLite-backed player repository. Every operation is executed
 * by DatabaseService away from the server thread.
 */
public final class PlayerRepository {
    private final DatabaseService database;

    public PlayerRepository(DatabaseService database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    public CompletableFuture<PlayerProfile> loadOrCreate(UUID uuid, String currentName) {
        Objects.requireNonNull(uuid, "uuid");
        if (currentName == null || currentName.isBlank()) {
            throw new IllegalArgumentException("Player name cannot be blank");
        }
        CompletableFuture<PlayerProfile> result = new CompletableFuture<>();
        database.execute(connection -> {
            String now = Instant.now().toString();
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT OR IGNORE INTO nx_players
                    (uuid, last_known_name, first_seen, last_seen) VALUES (?, ?, ?, ?)
                    """)) {
                insert.setString(1, uuid.toString());
                insert.setString(2, currentName);
                insert.setString(3, now);
                insert.setString(4, now);
                insert.executeUpdate();
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE nx_players SET last_known_name = ?, last_seen = ? WHERE uuid = ?")) {
                update.setString(1, currentName);
                update.setString(2, now);
                update.setString(3, uuid.toString());
                update.executeUpdate();
            }
            result.complete(readProfile(connection, uuid).orElseThrow());
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }

    public CompletableFuture<Optional<PlayerProfile>> find(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid");
        CompletableFuture<Optional<PlayerProfile>> result = new CompletableFuture<>();
        database.execute(connection -> result.complete(readProfile(connection, uuid)))
                .exceptionally(error -> {
                    result.completeExceptionally(unwrap(error));
                    return null;
                });
        return result;
    }

    /**
     * Applies a signed balance change and records it in the ledger atomically.
     * Positive delta deposits money; negative delta withdraws money.
     */
    public CompletableFuture<PlayerProfile> changeBalance(UUID uuid, long delta, String description) {
        Objects.requireNonNull(uuid, "uuid");
        if (delta == 0) throw new IllegalArgumentException("Balance change cannot be zero");
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Transaction description cannot be blank");
        }
        CompletableFuture<PlayerProfile> result = new CompletableFuture<>();
        database.execute(connection -> {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE nx_players SET balance = balance + ?
                        WHERE uuid = ? AND balance + ? >= 0
                        """)) {
                    update.setLong(1, delta);
                    update.setString(2, uuid.toString());
                    update.setLong(3, delta);
                    if (update.executeUpdate() != 1) {
                        throw new IllegalStateException("Player not found or insufficient funds");
                    }
                }
                try (PreparedStatement ledger = connection.prepareStatement("""
                        INSERT INTO nx_economy_transactions
                        (player_uuid, amount, transaction_type, description)
                        VALUES (?, ?, ?, ?)
                        """)) {
                    ledger.setString(1, uuid.toString());
                    ledger.setLong(2, delta);
                    ledger.setString(3, delta > 0 ? "DEPOSIT" : "WITHDRAW");
                    ledger.setString(4, description);
                    ledger.executeUpdate();
                }
                PlayerProfile profile = readProfile(connection, uuid).orElseThrow();
                connection.commit();
                result.complete(profile);
            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }


    /**
     * Records a death and, when applicable, credits a distinct player killer.
     * Both counters are changed in one database transaction.
     */
    public CompletableFuture<java.util.List<PlayerProfile>> recordDeath(UUID victimUuid, UUID killerUuid) {
        Objects.requireNonNull(victimUuid, "victimUuid");
        CompletableFuture<java.util.List<PlayerProfile>> result = new CompletableFuture<>();
        database.execute(connection -> {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement death = connection.prepareStatement(
                        "UPDATE nx_players SET deaths = deaths + 1 WHERE uuid = ?")) {
                    death.setString(1, victimUuid.toString());
                    if (death.executeUpdate() != 1) {
                        throw new IllegalStateException("Victim profile not found");
                    }
                }
                boolean creditedKiller = killerUuid != null && !killerUuid.equals(victimUuid);
                if (creditedKiller) {
                    try (PreparedStatement kill = connection.prepareStatement(
                            "UPDATE nx_players SET kills = kills + 1 WHERE uuid = ?")) {
                        kill.setString(1, killerUuid.toString());
                        creditedKiller = kill.executeUpdate() == 1;
                    }
                }
                java.util.List<PlayerProfile> updated = new java.util.ArrayList<>();
                updated.add(readProfile(connection, victimUuid).orElseThrow());
                if (creditedKiller) readProfile(connection, killerUuid).ifPresent(updated::add);
                connection.commit();
                result.complete(java.util.List.copyOf(updated));
            } catch (Exception exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(previousAutoCommit);
            }
        }).exceptionally(error -> {
            result.completeExceptionally(unwrap(error));
            return null;
        });
        return result;
    }

    private Optional<PlayerProfile> readProfile(java.sql.Connection connection, UUID uuid) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT uuid, last_known_name, balance, kills, deaths, first_seen, last_seen
                FROM nx_players WHERE uuid = ?
                """)) {
            query.setString(1, uuid.toString());
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) return Optional.empty();
                return Optional.of(new PlayerProfile(
                        UUID.fromString(row.getString("uuid")),
                        row.getString("last_known_name"),
                        row.getLong("balance"),
                        row.getLong("kills"),
                        row.getLong("deaths"),
                        Instant.parse(row.getString("first_seen")),
                        Instant.parse(row.getString("last_seen"))
                ));
            }
        }
    }

    private Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null
                ? error.getCause() : error;
    }
}
