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

    @Test
    void topIncludesOfflinePlayersExcludesStaffAndUsesDeterministicOrder() throws Exception {
        try(var db=new SqliteDatabaseService(temporaryDirectory.resolve("top.db"))){
            new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration())).get();
            var players=new PlayerRepository(db);var ranks=new RankRepository(db);
            UUID a=UUID.randomUUID(),b=UUID.randomUUID(),owner=UUID.randomUUID(),blank=UUID.randomUUID();
            players.loadOrCreate(a,"Aster").get();players.loadOrCreate(b,"Boreal").get();players.loadOrCreate(owner,"Admin").get();players.loadOrCreate(blank,"Zero").get();
            players.changeBalance(b,200,"test").get();players.changeBalance(a,200,"test").get();players.changeBalance(owner,9999,"test").get();
            ranks.assign(owner,"owner",null,"test").get();
            assertEquals(List.of(a,b),players.top(PlayerRepository.TopMetric.BALANCE,10).get().stream().map(PlayerRepository.TopEntry::uuid).toList());
            assertEquals(List.of(a),players.top(PlayerRepository.TopMetric.BALANCE,1).get().stream().map(PlayerRepository.TopEntry::uuid).toList());
            players.recordDeath(a,b).get();players.recordDeath(a,owner).get();
            assertEquals(List.of(b),players.top(PlayerRepository.TopMetric.KILLS,10).get().stream().map(PlayerRepository.TopEntry::uuid).toList());
            assertThrows(ExecutionException.class,()->players.top(PlayerRepository.TopMetric.KILLS,1000).get());
        }
    }

    @Test
    void higherDonorRanksKeepEarlierPerksWithoutStaffPermissions() {
        var ranks=List.of("vip","premium","hero","elite","overlord","legend","phantom","titan","divine","nexus");
        var old=ru.nexora.players.model.RankDefinition.get("default");
        for(String name:ranks){
            var rank=ru.nexora.players.model.RankDefinition.get(name);
            assertTrue(rank.homes()>=old.homes());assertTrue(rank.permissions().containsAll(old.permissions()));
            assertFalse(rank.administrative());assertTrue(rank.permissions().stream().allMatch(p->p.startsWith("nexora.perk.")));
            old=rank;
        }
    }
    @Test
    void rejectsBlankPlayerNames() throws Exception {
        try (SqliteDatabaseService database =
                     new SqliteDatabaseService(temporaryDirectory.resolve("validation-test.db"))) {
            PlayerRepository repository = new PlayerRepository(database);
            assertThrows(IllegalArgumentException.class,
                    () -> repository.loadOrCreate(UUID.randomUUID(), " "));
        }
    }

    @Test
    void harvestCapsAndTransfersAreDurableAtomicAndShareBalance() throws Exception {
        Path path=temporaryDirectory.resolve("gameplay.db");
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        try(SqliteDatabaseService database=new SqliteDatabaseService(path)){
            new MigrationRunner(database).migrate(List.of(new PlayerSchemaMigration())).get();
            PlayerRepository repo=new PlayerRepository(database);
            repo.loadOrCreate(a,"Farmer").get();repo.loadOrCreate(b,"Trader").get();
            var first=repo.rewardHarvest(a,8,10);
            var second=repo.rewardHarvest(a,8,10);
            assertEquals(10L,first.get()+second.get());
            assertEquals(0L,repo.rewardHarvest(a,1,10).get());
            repo.transfer(a,b,7).get();
            assertEquals(3L,repo.find(a).get().orElseThrow().balance());
            assertEquals(7L,repo.find(b).get().orElseThrow().balance());
            assertThrows(ExecutionException.class,()->repo.transfer(a,b,4).get());
            assertThrows(ExecutionException.class,()->repo.transfer(b,UUID.randomUUID(),1).get());
            assertEquals(3L,repo.find(a).get().orElseThrow().balance());
            assertEquals(7L,repo.find(b).get().orElseThrow().balance());
            String order="SHOP_BUY:"+UUID.randomUUID();
            repo.adjustGameplay(b,-2,order).get();
            repo.adjustGameplay(b,-2,order).get();
            assertEquals(5L,repo.find(b).get().orElseThrow().balance());
            assertThrows(ExecutionException.class,()->repo.adjustGameplay(b,-3,order).get());
            repo.adjustGameplay(b,2,"SHOP_REFUND:"+UUID.randomUUID()).get();
        }
        try(SqliteDatabaseService database=new SqliteDatabaseService(path)){
            PlayerRepository repo=new PlayerRepository(database);
            assertEquals(0L,repo.rewardHarvest(a,4,10).get());
            assertEquals(7L,repo.find(b).get().orElseThrow().balance());
        }
    }
}
