package ru.nexora.logger;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Central logging facade. Can later be adapted to the host server logger.
 */
public final class NexoraLog {
    private final Logger logger;

    public NexoraLog(String name) {
        this(Logger.getLogger(name));
    }

    public NexoraLog(Logger logger) {
        this.logger = logger;
    }

    public void info(String message) { logger.info(message); }
    public void warning(String message) { logger.warning(message); }
    public void error(String message, Throwable error) { logger.log(Level.SEVERE, message, error); }
    public Logger unwrap() { return logger; }
}
