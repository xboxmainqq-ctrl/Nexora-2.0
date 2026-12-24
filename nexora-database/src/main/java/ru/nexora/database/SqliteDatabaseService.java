package ru.nexora.database;

import ru.nexora.api.database.DatabaseService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-writer SQLite service. All JDBC work is executed away from the
 * Nukkit server thread on a dedicated daemon executor.
 */
public final class SqliteDatabaseService implements DatabaseService {
    private final String jdbcUrl;
    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();

    public SqliteDatabaseService(Path databaseFile) throws Exception {
        Objects.requireNonNull(databaseFile, "databaseFile");
        Path absolute = databaseFile.toAbsolutePath();
        Files.createDirectories(absolute.getParent());
        // Register the bundled driver explicitly. This also avoids relying on
        // META-INF/services discovery after the plugin is assembled into one JAR.
        Class.forName("org.sqlite.JDBC");
        this.jdbcUrl = "jdbc:sqlite:" + absolute;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "NEXORA-SQLite");
            thread.setDaemon(true);
            return thread;
        });
        try (Connection connection = openConnection();
             java.sql.Statement statement = connection.createStatement()) {
            // journal_mode returns a ResultSet; consume and close it before
            // issuing the remaining connection-level PRAGMAs.
            try (java.sql.ResultSet result = statement.executeQuery("PRAGMA journal_mode=WAL")) {
                while (result.next()) {
                    // Consume the returned journal mode.
                }
            }
            statement.execute("PRAGMA foreign_keys=ON");
            statement.execute("PRAGMA busy_timeout=5000");
        }
    }

    @Override
    public CompletableFuture<Void> execute(DatabaseWork work) {
        Objects.requireNonNull(work, "work");
        if (closed.get()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Database is closed"));
        }
        return CompletableFuture.runAsync(() -> {
            try (Connection connection = openConnection()) {
                work.run(connection);
            } catch (Exception exception) {
                throw new java.util.concurrent.CompletionException(exception);
            }
        }, executor);
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(jdbcUrl);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdown();
        }
    }
}
