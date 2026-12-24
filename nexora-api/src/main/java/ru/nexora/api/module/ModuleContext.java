package ru.nexora.api.module;

import ru.nexora.api.database.DatabaseService;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Shared services and paths exposed to modules during their lifecycle.
 */
public record ModuleContext(Path dataDirectory, Logger logger, DatabaseService database) {
    public ModuleContext {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(logger, "logger");
    }

    /** Backwards-compatible constructor for modules that do not use a database. */
    public ModuleContext(Path dataDirectory, Logger logger) {
        this(dataDirectory, logger, null);
    }

    public Optional<DatabaseService> databaseService() {
        return Optional.ofNullable(database);
    }
}
