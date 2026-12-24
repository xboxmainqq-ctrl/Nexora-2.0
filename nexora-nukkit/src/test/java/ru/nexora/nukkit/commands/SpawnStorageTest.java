package ru.nexora.nukkit.commands;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SpawnStorageTest {
    @TempDir Path temp;

    @Test void savesAndLoadsSpawnAcrossInstances() throws IOException {
        SpawnStorage storage = new SpawnStorage(temp);
        SpawnData expected = new SpawnData("world", 12.5, 68, -31.25, 90, -10);
        storage.save(expected);
        assertEquals(expected, new SpawnStorage(temp).load().orElseThrow());
    }

    @Test void clearRemovesSpawn() throws IOException {
        SpawnStorage storage = new SpawnStorage(temp);
        storage.save(new SpawnData("world", 0, 64, 0, 0, 0));
        storage.clear();
        assertTrue(storage.load().isEmpty());
    }

    @Test void rejectsInvalidSpawnData() {
        assertThrows(IllegalArgumentException.class, () -> new SpawnData("world", Double.NaN, 64, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SpawnData(" ", 0, 64, 0, 0, 0));
    }
}
