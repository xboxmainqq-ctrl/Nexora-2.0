package ru.nexora.players.storage;

import ru.nexora.database.migration.DatabaseMigration;
import java.sql.Connection;
import java.sql.Statement;

/** Adds independent rank storage without changing player profile rows. */
public final class RankSchemaMigration implements DatabaseMigration {
    @Override public int version() { return 2; }
    @Override public String description() { return "Create persistent player ranks"; }
    @Override public void apply(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS nx_player_ranks (
                    player_uuid TEXT PRIMARY KEY NOT NULL,
                    rank_key TEXT NOT NULL,
                    expires_at TEXT,
                    assigned_by TEXT NOT NULL,
                    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
            statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_nx_player_ranks_expiry ON nx_player_ranks(expires_at)");
        }
    }
}
