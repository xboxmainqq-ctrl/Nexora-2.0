package ru.nexora.gameplay.arenaevents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.arenaevents.RoundState.Mode.*;

final class AwardRepositoryTest {
    @TempDir Path temp;
    long ledger(SqliteDatabaseService db,UUID id)throws Exception{
        var v=new CompletableFuture<Long>();
        db.execute(c->{try(var p=c.prepareStatement("SELECT COUNT(*) FROM nx_economy_transactions WHERE player_uuid=? AND description LIKE 'ARENA_EVENT:%'")){
            p.setString(1,id.toString());try(var r=p.executeQuery()){r.next();v.complete(r.getLong(1));}
        }}).get();return v.get();
    }
    private AwardRepository setup(SqliteDatabaseService db,UUID... ids)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        for(UUID id:ids)new PlayerRepository(db).loadOrCreate(id,"Player"+id.toString().substring(0,6)).get();
        AwardRepository r=new AwardRepository(db);r.initialize().get();return r;
    }
    @Test void duplicateRoundCannotPayOtherPlayerAndDailyCapIsAtomic()throws Exception{
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),same=UUID.randomUUID();
        Instant now=Instant.parse("2026-03-01T10:00:00Z");
        Path file=temp.resolve("cap.db");
        try(SqliteDatabaseService db=new SqliteDatabaseService(file)){
            AwardRepository r=setup(db,a,b);
            var first=r.award(same,CAPTURE,a,now,3,false);var second=r.award(same,MYSTIC,b,now,3,false);
            assertEquals(180,first.get().money());assertTrue(second.get().duplicate());
            assertEquals(140,r.award(UUID.randomUUID(),MYSTIC,a,now,3,false).get().money());
            assertEquals(180,r.award(UUID.randomUUID(),CAPTURE,a,now,3,false).get().money());
            assertTrue(r.award(UUID.randomUUID(),CAPTURE,a,now,3,false).get().limited());
            assertEquals(500,new PlayerRepository(db).find(a).get().orElseThrow().balance());
            assertEquals(3,new GameplayRepository(db).wallet(a).get().keys());assertEquals(3,ledger(db,a));
            assertEquals(0,new PlayerRepository(db).find(b).get().orElseThrow().balance());
        }
        try(SqliteDatabaseService db=new SqliteDatabaseService(file)){
            AwardRepository r=setup(db);assertTrue(r.award(same,CAPTURE,a,now.plus(Duration.ofDays(1)),3,false).get().duplicate());
            assertEquals(180,r.award(UUID.randomUUID(),CAPTURE,a,now.plus(Duration.ofDays(1)),3,false).get().money());
        }
    }
    @Test void soloMysticIsOncePerDayAndNeverAwardsKeys()throws Exception{
        UUID a=UUID.randomUUID();
        Instant now=Instant.parse("2026-03-01T23:59:50Z");
        try(SqliteDatabaseService db=new SqliteDatabaseService(temp.resolve("solo.db"))){
            AwardRepository r=setup(db,a);
            var first=r.award(UUID.randomUUID(),MYSTIC,a,now,3,true).get();
            assertEquals(60,first.money());assertEquals(0,first.keys());
            assertTrue(r.award(UUID.randomUUID(),MYSTIC,a,now,3,true).get().limited());
            assertEquals(60,r.award(UUID.randomUUID(),MYSTIC,a,now.plusSeconds(10),3,true).get().money());
            assertEquals(0,new GameplayRepository(db).wallet(a).get().keys());
            assertEquals(120,new PlayerRepository(db).find(a).get().orElseThrow().balance());
        }
    }
    @Test void walletFailureRollsBackMoneyLedgerAndRoundMarker()throws Exception{
        UUID a=UUID.randomUUID(),round=UUID.randomUUID();Instant now=Instant.now();
        try(SqliteDatabaseService db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            AwardRepository r=setup(db,a);
            db.execute(c->{try(var p=c.prepareStatement("INSERT INTO nx_gameplay_wallet(uuid,keys) VALUES (?,1000000)")){
                p.setString(1,a.toString());p.executeUpdate();
            }}).get();
            assertThrows(ExecutionException.class,()->r.award(round,CAPTURE,a,now,3,false).get());
            assertEquals(0,new PlayerRepository(db).find(a).get().orElseThrow().balance());assertEquals(0,ledger(db,a));
            db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_gameplay_wallet SET keys=0 WHERE uuid=?")){
                p.setString(1,a.toString());p.executeUpdate();
            }}).get();
            assertEquals(180,r.award(round,CAPTURE,a,now,3,false).get().money());
            assertEquals(1,ledger(db,a));
        }
    }
}
