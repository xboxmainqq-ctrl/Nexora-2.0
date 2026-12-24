package ru.nexora.players.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class PlayerRepositoryTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void createsProfilesAndAppliesBalanceChangesAtomically() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("players-test.db"))) {
            new MigrationRunner(database)
                    .migrate(List.of(new PlayerSchemaMigration()))
                    .get();

            PlayerRepository repository = new PlayerRepository(database);
            UUID playerId = UUID.randomUUID();

            var created = repository.loadOrCreate(playerId, "NexoraTester").get();
            assertEquals("NexoraTester", created.lastKnownName());
            assertEquals(0L, created.balance());
            assertEquals(0L, created.kills());
            assertEquals(0L, created.deaths());

            var deposited = repository.changeBalance(playerId, 250L, "test deposit").get();
            assertEquals(250L, deposited.balance());

            var withdrawn = repository.changeBalance(playerId, -90L, "test purchase").get();
            assertEquals(160L, withdrawn.balance());

            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> repository.changeBalance(playerId, -200L, "overspend").get());
            assertTrue(failure.getCause().getMessage().contains("Insufficient funds")
                    || failure.getCause().getMessage().contains("Player not found"));

            assertEquals(160L, repository.find(playerId).get().orElseThrow().balance());
        }
    }

    @Test

    @Test
    void recordsDeathsAndCreditsOnlyDistinctExistingPlayerKillers() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("combat-test.db"))) {
            new MigrationRunner(database).migrate(List.of(new PlayerSchemaMigration())).get();
            PlayerRepository repository = new PlayerRepository(database);
            UUID victimId = UUID.randomUUID();
            UUID killerId = UUID.randomUUID();
            repository.loadOrCreate(victimId, "Victim").get();
            repository.loadOrCreate(killerId, "Killer").get();

            var firstDeath = repository.recordDeath(victimId, killerId).get();
            assertEquals(2, firstDeath.size());
            assertEquals(1L, repository.find(victimId).get().orElseThrow().deaths());
            assertEquals(1L, repository.find(killerId).get().orElseThrow().kills());

            repository.recordDeath(victimId, victimId).get();
            repository.recordDeath(victimId, null).get();
            assertEquals(3L, repository.find(victimId).get().orElseThrow().deaths());
            assertEquals(1L, repository.find(killerId).get().orElseThrow().kills());
        }
    }

    void rejectsBlankPlayerNames() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("validation-test.db"))) {
            PlayerRepository repository = new PlayerRepository(database);
            assertThrows(IllegalArgumentException.class,
                    () -> repository.loadOrCreate(UUID.randomUUID(), " "));
        }
    }
}
