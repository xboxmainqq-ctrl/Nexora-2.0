package ru.nexora.api.module;

import java.nio.file.Path;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * Services and paths exposed to a module during its lifecycle.
 */
public record ModuleContext(Path dataDirectory, Logger logger) {
    public ModuleContext {
        Objects.requireNonNull(dataDirectory, "dataDirectory");
        Objects.requireNonNull(logger, "logger");
    }
}
