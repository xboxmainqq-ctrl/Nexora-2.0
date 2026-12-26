package ru.nexora.gameplay.hunt;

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
import static ru.nexora.gameplay.hunt.HuntCatalog.*;
import static ru.nexora.gameplay.hunt.HuntRepository.*;

class HuntRepositoryTest {
    @TempDir Path temp;
    static final class MutableClock extends Clock{
        Instant instant=Instant.parse("2026-03-01T10:00:00Z");
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return instant;}
        void advance(Duration d){instant=instant.plus(d);}
    }
    private HuntRepository setup(SqliteDatabaseService db,UUID id,Clock time)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        new PlayerRepository(db).loadOrCreate(id,"Hunter").get();
        HuntRepository repo=new HuntRepository(db,time);repo.initialize().get();return repo;
    }
    private static List<Kill> kills(UUID id,Species species,boolean elite,int count,Instant time){
        List<Kill> events=new ArrayList<>();for(int i=0;i<count;i++)events.add(new Kill(id,species,elite,time));return events;
    }
    @Test void contractMustBeAcceptedAndMatchingAndRewardExactlyOnce()throws Exception{
        var time=new MutableClock();UUID id=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(temp.resolve("accept.db"))){
            HuntRepository r=setup(db,id,time);
            assertEquals(Result.LOCKED,r.accept(id,contract("elite")).get());
            r.record(kills(id,Species.ZOMBIE,false,20,time.instant())).get();
            time.advance(Duration.ofSeconds(1));
            assertEquals(Result.OK,r.accept(id,contract("undead")).get());
            assertEquals(Result.ACTIVE,r.accept(id,contract("scout")).get());
            r.record(kills(id,Species.ZOMBIE,false,5,time.instant().minusSeconds(1))).get();
            r.record(kills(id,Species.SPIDER,false,15,time.instant())).get();
            assertEquals(0,r.read(id).get().active().kills());
            assertEquals(Result.NOT_READY,r.claim(id,null).get());
            r.record(kills(id,Species.SKELETON,false,13,time.instant())).get();
            assertEquals(10,r.read(id).get().active().kills());
            String token=r.read(id).get().active().token();
            var a=r.claim(id,token);var b=r.claim(id,token);
            assertEquals(Result.OK,a.get());assertEquals(Result.NO_ACTIVE,b.get());
            assertEquals(Result.ALREADY,r.accept(id,contract("undead")).get());
            assertEquals(100,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            assertEquals(1,r.read(id).get().contracts());
        }
    }
    @Test void killXpAndDailyContractPayoutAreBoundedAndDayResets()throws Exception{
        var time=new MutableClock();UUID id=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(temp.resolve("limit.db"))){
            HuntRepository r=setup(db,id,time);
            r.record(kills(id,Species.ZOMBIE,true,100,time.instant())).get();
            Profile profile=r.read(id).get();assertEquals(180,profile.xp());assertEquals(180,profile.dailyKillXp());assertEquals(100,profile.elites());
            assertEquals(Result.OK,r.accept(id,contract("scout")).get());r.record(kills(id,Species.ZOMBIE,false,12,time.instant())).get();assertEquals(Result.OK,r.claim(id,null).get());
            assertEquals(Result.OK,r.accept(id,contract("undead")).get());r.record(kills(id,Species.ZOMBIE,false,10,time.instant())).get();assertEquals(Result.OK,r.claim(id,null).get());
            assertEquals(Result.OK,r.accept(id,contract("caves")).get());r.record(kills(id,Species.SPIDER,false,8,time.instant())).get();assertEquals(Result.OK,r.claim(id,null).get());
            assertEquals(Result.LIMIT,r.accept(id,contract("night")).get());
            assertEquals(3,r.read(id).get().dailyClaims());assertEquals(315,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            time.advance(Duration.ofDays(1));r.prune(dayOf(time.instant())).get();
            assertEquals(0,r.read(id).get().dailyClaims());
            assertEquals(Result.OK,r.accept(id,contract("scout")).get());r.record(kills(id,Species.ZOMBIE,false,1,time.instant())).get();
            assertEquals(3,r.read(id).get().dailyKillXp());assertEquals(3,r.read(id).get().contracts());
        }
    }
    @Test void expiredAndAbandonedContractsCannotBeClaimedOrClickedByOldToken()throws Exception{
        var time=new MutableClock();UUID id=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(temp.resolve("expire.db"))){
            HuntRepository r=setup(db,id,time);assertEquals(Result.OK,r.accept(id,contract("scout")).get());
            String oldToken=r.read(id).get().active().token();
            r.record(kills(id,Species.ZOMBIE,false,12,time.instant())).get();
            time.advance(Duration.ofMinutes(90));assertEquals(Result.EXPIRED,r.claim(id,oldToken).get());
            assertEquals(Result.OK,r.accept(id,contract("scout")).get());
            assertEquals(Result.STALE,r.abandon(id,oldToken).get());
            assertEquals(Result.STALE,r.claim(id,oldToken).get());
            assertEquals(0,r.read(id).get().active().kills());
            assertEquals(Result.OK,r.abandon(id,null).get());
            time.instant=Instant.parse("2026-03-01T23:59:50Z");
            assertEquals(Result.OK,r.accept(id,contract("scout")).get());
            r.record(kills(id,Species.ZOMBIE,false,12,time.instant())).get();
            time.advance(Duration.ofSeconds(10));assertEquals(Result.EXPIRED,r.claim(id,null).get());
            assertEquals(0,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }
    @Test void eliteContractsNeedActualElitesAndBestiaryMilestonesPersist()throws Exception{
        var time=new MutableClock();Path path=temp.resolve("elite.db");UUID id=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(path)){
            HuntRepository r=setup(db,id,time);r.record(kills(id,Species.ZOMBIE,false,80,time.instant())).get();
            time.advance(Duration.ofDays(1));r.record(kills(id,Species.ZOMBIE,false,50,time.instant())).get();
            assertEquals(Result.OK,r.accept(id,contract("elite")).get());
            r.record(kills(id,Species.ZOMBIE,false,30,time.instant())).get();
            assertEquals(0,r.read(id).get().active().kills());
            r.record(kills(id,Species.SKELETON,true,2,time.instant())).get();
            assertEquals(Result.OK,r.claim(id,null).get());
            assertEquals(Result.OK,r.milestone(id,Species.ZOMBIE,0).get());
            assertEquals(Result.NOT_READY,r.milestone(id,Species.SKELETON,0).get());
            assertEquals(Result.OK,r.milestone(id,Species.ZOMBIE,1).get());
            assertEquals(Result.OK,r.milestone(id,Species.ZOMBIE,2).get());
        }
        try(var db=new SqliteDatabaseService(path)){
            HuntRepository r=setup(db,id,time);
            assertEquals(Result.ALREADY,r.milestone(id,Species.ZOMBIE,2).get());
            assertEquals(160,r.read(id).get().bestiary().get(Species.ZOMBIE).kills());
            var wallet=new GameplayRepository(db).wallet(id).get();assertEquals(5,wallet.coins());assertEquals(2,wallet.keys());
            assertEquals(570,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }
    @Test void failedWalletWriteRollsBackClaimAndMoneyAndCanBeRetried()throws Exception{
        var time=new MutableClock();UUID id=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            HuntRepository r=setup(db,id,time);r.record(kills(id,Species.ZOMBIE,false,25,time.instant())).get();
            db.execute(c->{try(var p=c.prepareStatement("INSERT INTO nx_gameplay_wallet(uuid,coins) VALUES (?,1000000000)")){
                p.setString(1,id.toString());p.executeUpdate();
            }}).get();
            assertThrows(ExecutionException.class,()->r.milestone(id,Species.ZOMBIE,1).get());
            assertEquals(0,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            assertFalse(r.read(id).get().bestiary().get(Species.ZOMBIE).claims().contains(25));
            db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=0 WHERE uuid=?")){
                p.setString(1,id.toString());p.executeUpdate();
            }}).get();
            assertEquals(Result.OK,r.milestone(id,Species.ZOMBIE,1).get());
            assertEquals(85,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            assertEquals(1,new GameplayRepository(db).wallet(id).get().coins());
        }
    }
}
