package ru.nexora.players.storage;

import ru.nexora.database.migration.DatabaseMigration;

import java.sql.Connection;
import java.sql.Statement;

/** Creates the first persistent player/economy schema. */
public final class PlayerSchemaMigration implements DatabaseMigration {
    @Override
    public int version() {
        return 1;
    }

    @Override
    public String description() {
        return "Create player profiles and economy ledger";
    }

    @Override
    public void apply(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS nx_players (
                        uuid TEXT PRIMARY KEY NOT NULL,
                        last_known_name TEXT NOT NULL,
                        balance INTEGER NOT NULL DEFAULT 0 CHECK(balance >= 0),
                        kills INTEGER NOT NULL DEFAULT 0 CHECK(kills >= 0),
                        deaths INTEGER NOT NULL DEFAULT 0 CHECK(deaths >= 0),
                        first_seen TEXT NOT NULL,
                        last_seen TEXT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS nx_economy_transactions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_uuid TEXT NOT NULL,
                        amount INTEGER NOT NULL,
                        transaction_type TEXT NOT NULL,
                        description TEXT NOT NULL,
                        created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY(player_uuid) REFERENCES nx_players(uuid)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE INDEX IF NOT EXISTS idx_nx_economy_player
                    ON nx_economy_transactions(player_uuid, id DESC)
                    """);
        }
    }
}
