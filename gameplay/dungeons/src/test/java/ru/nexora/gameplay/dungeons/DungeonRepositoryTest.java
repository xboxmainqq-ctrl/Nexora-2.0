package ru.nexora.gameplay.dungeons;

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
import static ru.nexora.gameplay.dungeons.DungeonRepository.*;

class DungeonRepositoryTest {
    @TempDir Path temp;
    static final Origin ORIGIN=new Origin("world",12.5,65,-12.5,90,0);
    static final class MutableClock extends Clock{
        Instant instant=Instant.parse("2026-03-01T10:00:00Z");
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return instant;}
        void advance(Duration d){instant=instant.plus(d);}
    }
    private DungeonRepository open(SqliteDatabaseService db,UUID id,Clock time)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        new PlayerRepository(db).loadOrCreate(id,"DungeonTester").get();
        DungeonRepository repo=new DungeonRepository(db,time);repo.initialize().get();return repo;
    }
    @Test void preparedRunsCannotRewardAndSameTokenPaysExactlyOnceAcrossRestart()throws Exception{
        Path file=temp.resolve("once.db");UUID id=UUID.randomUUID();var time=new MutableClock();String token;
        try(var db=new SqliteDatabaseService(file)){
            DungeonRepository r=open(db,id,time);
            Begin first=r.begin(id,ORIGIN,600).get();
            assertEquals(Result.OK,first.result());token=first.run().token();
            assertEquals(Result.ACTIVE,r.begin(id,ORIGIN,600).get().result());
            assertEquals(Result.NOT_RUNNING,r.reward(id,token).get());
            assertEquals(Result.STALE,r.confirm(id,"wrong").get());
            assertEquals(Result.OK,r.confirm(id,token).get());
            assertEquals(1,r.read(id).get().attempts());
            var a=r.reward(id,token);var b=r.reward(id,token);
            assertEquals(Result.OK,a.get());assertEquals(Result.ALREADY,b.get());
            assertEquals(MONEY,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            var w=new GameplayRepository(db).wallet(id).get();assertEquals(COINS,w.coins());assertEquals(KEYS,w.keys());
            assertEquals("won",r.read(id).get().recovery().state());
        }
        try(var db=new SqliteDatabaseService(file)){
            DungeonRepository r=open(db,id,time);
            assertEquals(ORIGIN,r.read(id).get().recovery().origin());
            assertEquals(Result.ALREADY,r.reward(id,token).get());
            assertFalse(r.returned(id,"not-this-run").get());assertTrue(r.returned(id,token).get());
            assertNull(r.read(id).get().recovery());assertEquals(1,r.read(id).get().wins());
            assertEquals(Result.COOLDOWN,r.begin(id,ORIGIN,600).get().result());
            assertEquals(MONEY,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }
    @Test void dailyWinsCappedAndMidnightResets()throws Exception{
        UUID id=UUID.randomUUID();var time=new MutableClock();
        try(var db=new SqliteDatabaseService(temp.resolve("day.db"))){
            DungeonRepository r=open(db,id,time);
            for(int i=0;i<DAILY_LIMIT;i++){
                var run=r.begin(id,ORIGIN,600).get().run();
                assertEquals(Result.OK,r.confirm(id,run.token()).get());
                assertEquals(Result.OK,r.reward(id,run.token()).get());
                assertTrue(r.returned(id,run.token()).get());time.advance(Duration.ofMinutes(31));
            }
            assertEquals(Result.LIMIT,r.begin(id,ORIGIN,600).get().result());
            time.advance(Duration.ofDays(1));r.prune().get();
            assertEquals(0,r.read(id).get().dailyWins());assertEquals(DAILY_LIMIT,r.read(id).get().wins());
            assertEquals(Result.OK,r.begin(id,ORIGIN,600).get().result());
        }
    }
    @Test void failureBeforeEntryClearsWithoutCooldownButAbortedAttemptKeepsCooldown()throws Exception{
        UUID id=UUID.randomUUID();var time=new MutableClock();
        try(var db=new SqliteDatabaseService(temp.resolve("abort.db"))){
            DungeonRepository r=open(db,id,time);
            var first=r.begin(id,ORIGIN,600).get().run();assertTrue(r.returned(id,first.token()).get());
            var second=r.begin(id,ORIGIN,600).get().run();assertNotEquals(first.token(),second.token());
            assertEquals(Result.STALE,r.confirm(id,first.token()).get());
            assertEquals(Result.OK,r.confirm(id,second.token()).get());
            time.advance(Duration.ofMinutes(10));assertEquals(Result.EXPIRED,r.reward(id,second.token()).get());
            assertTrue(r.returned(id,second.token()).get());assertEquals(Result.COOLDOWN,r.begin(id,ORIGIN,600).get().result());
            time.advance(Duration.ofMinutes(5));assertEquals(Result.OK,r.begin(id,ORIGIN,600).get().result());
            assertEquals(1,r.read(id).get().attempts());assertEquals(0,r.read(id).get().wins());
        }
    }
    @Test void walletFailureRollsBackEntireWinNotRecoveryAndCanRetry()throws Exception{
        UUID id=UUID.randomUUID();var time=new MutableClock();
        try(var db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            DungeonRepository r=open(db,id,time);var run=r.begin(id,ORIGIN,600).get().run();
            assertEquals(Result.OK,r.confirm(id,run.token()).get());
            db.execute(c->{try(var s=c.prepareStatement("INSERT INTO nx_gameplay_wallet(uuid,coins) VALUES (?,1000000000)")){
                s.setString(1,id.toString());s.executeUpdate();
            }}).get();
            assertThrows(ExecutionException.class,()->r.reward(id,run.token()).get());
            assertEquals(0,r.read(id).get().wins());assertEquals(0,r.read(id).get().dailyWins());
            assertEquals("running",r.read(id).get().recovery().state());
            assertEquals(0,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            db.execute(c->{try(var s=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=0 WHERE uuid=?")){
                s.setString(1,id.toString());s.executeUpdate();
            }}).get();
            assertEquals(Result.OK,r.reward(id,run.token()).get());
            assertEquals(MONEY,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }
}
