package ru.nexora.api.database;

import java.sql.Connection;
import java.util.concurrent.CompletableFuture;

/**
 * Asynchronous database access. Callers must not use returned connections
 * from the server thread.
 */
public interface DatabaseService extends AutoCloseable {
    CompletableFuture<Void> execute(DatabaseWork work);

    @Override
    void close();

    @FunctionalInterface
    interface DatabaseWork {
        void run(Connection connection) throws Exception;
    }
}
