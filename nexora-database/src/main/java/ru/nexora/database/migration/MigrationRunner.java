package ru.nexora.database.migration;
import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
public final class MigrationRunner {
    private final DatabaseService database;
    public MigrationRunner(DatabaseService database) { this.database = Objects.requireNonNull(database); }
    public CompletableFuture<Integer> migrate(List<DatabaseMigration> migrations) {
        List<DatabaseMigration> ordered = new ArrayList<>(migrations);
        ordered.sort(Comparator.comparingInt(DatabaseMigration::version));
        Set<Integer> versions = new HashSet<>();
        for (DatabaseMigration migration : ordered) {
            if (migration.version() < 1) throw new IllegalArgumentException("Migration versions must be positive");
            if (!versions.add(migration.version())) throw new IllegalArgumentException("Duplicate migration version: " + migration.version());
        }
        CompletableFuture<Integer> result = new CompletableFuture<>();
        database.execute(connection -> {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                ensureHistory(connection);
                Set<Integer> applied = appliedVersions(connection);
                int latest = applied.stream().mapToInt(Integer::intValue).max().orElse(0);
                for (DatabaseMigration migration : ordered) {
                    if (applied.contains(migration.version())) continue;
                    migration.apply(connection);
                    record(connection, migration);
                    latest = migration.version();
                }
                connection.commit();
                result.complete(latest);
            } catch (Exception error) {
                connection.rollback();
                throw error;
            } finally { connection.setAutoCommit(autoCommit); }
        }).exceptionally(error -> { result.completeExceptionally(error); return null; });
        return result;
    }
    private void ensureHistory(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nexora_schema_history (version INTEGER PRIMARY KEY, description TEXT NOT NULL, applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }
    }
    private Set<Integer> appliedVersions(Connection c) throws SQLException {
        Set<Integer> versions = new HashSet<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT version FROM nexora_schema_history")) {
            while (rs.next()) versions.add(rs.getInt(1));
        }
        return versions;
    }
    private void record(Connection c, DatabaseMigration migration) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO nexora_schema_history(version, description) VALUES (?, ?)")) {
            s.setInt(1, migration.version()); s.setString(2, migration.description()); s.executeUpdate();
        }
    }
}
