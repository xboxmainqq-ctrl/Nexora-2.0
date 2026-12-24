package ru.nexora.nukkit.commands;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.Properties;

public final class SpawnStorage {
    private final Path file;

    public SpawnStorage(Path dataDirectory) {
        this.file = dataDirectory.resolve("spawn.properties");
    }

    public synchronized Optional<SpawnData> load() throws IOException {
        if (!Files.exists(file)) return Optional.empty();
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) { p.load(reader); }
        try {
            return Optional.of(new SpawnData(required(p, "world"),
                    Double.parseDouble(required(p, "x")),
                    Double.parseDouble(required(p, "y")),
                    Double.parseDouble(required(p, "z")),
                    Float.parseFloat(required(p, "yaw")),
                    Float.parseFloat(required(p, "pitch"))));
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid spawn.properties: " + ex.getMessage(), ex);
        }
    }

    public synchronized void save(SpawnData spawn) throws IOException {
        Properties p = new Properties();
        p.setProperty("world", spawn.world());
        p.setProperty("x", Double.toString(spawn.x()));
        p.setProperty("y", Double.toString(spawn.y()));
        p.setProperty("z", Double.toString(spawn.z()));
        p.setProperty("yaw", Float.toString(spawn.yaw()));
        p.setProperty("pitch", Float.toString(spawn.pitch()));
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp)) { p.store(writer, "NEXORA server spawn"); }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public synchronized void clear() throws IOException { Files.deleteIfExists(file); }

    private String required(Properties p, String key) {
        String value = p.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("missing " + key);
        return value;
    }
}
