package ru.nexora.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Small dependency-free properties configuration service.
 */
public final class ConfigService {
    private final Path file;
    private final Properties values = new Properties();

    public ConfigService(Path file) {
        this.file = file;
    }

    public synchronized void load() throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        if (!Files.exists(file)) {
            save();
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            values.load(reader);
        }
    }

    public synchronized void save() throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (Writer writer = Files.newBufferedWriter(file)) {
            values.store(writer, "NEXORA configuration");
        }
    }

    public synchronized String getString(String key, String fallback) {
        return values.getProperty(key, fallback);
    }

    public synchronized boolean getBoolean(String key, boolean fallback) {
        return Boolean.parseBoolean(values.getProperty(key, Boolean.toString(fallback)));
    }

    public synchronized int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(values.getProperty(key, Integer.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public synchronized void set(String key, String value) {
        values.setProperty(key, value);
    }
}
