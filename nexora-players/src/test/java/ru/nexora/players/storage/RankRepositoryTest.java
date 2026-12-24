package ru.nexora.players.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RankRepositoryTest {
    @TempDir Path temporaryDirectory;

    @Test
    void persistsPermanentAndTemporaryRanksAndRemovesAssignments() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("ranks-test.db"))) {
            new MigrationRunner(database)
                    .migrate(List.of(new PlayerSchemaMigration(), new RankSchemaMigration())).get();
            RankRepository repository = new RankRepository(database);
            UUID player = UUID.randomUUID();

            repository.assign(player, "nexus", null, "CONSOLE").get();
            var permanent = repository.find(player).get().orElseThrow();
            assertEquals("nexus", permanent.rankKey());
            assertNull(permanent.expiresAt());
            assertEquals("CONSOLE", permanent.assignedBy());

            Instant expiry = Instant.now().plusSeconds(3600);
            repository.assign(player, "vip", expiry, "Admin").get();
            assertEquals(expiry, repository.find(player).get().orElseThrow().expiresAt());

            repository.remove(player).get();
            assertTrue(repository.find(player).get().isEmpty());
        }
    }

    @Test
    void automaticallyRemovesExpiredRanks() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("expired-ranks-test.db"))) {
            new MigrationRunner(database)
                    .migrate(List.of(new PlayerSchemaMigration(), new RankSchemaMigration())).get();
            RankRepository repository = new RankRepository(database);
            UUID player = UUID.randomUUID();
            repository.assign(player, "vip", Instant.now().minusSeconds(10), "Admin").get();

            assertTrue(repository.find(player).get().isEmpty());
            assertTrue(repository.find(player).get().isEmpty());
        }
    }
}
