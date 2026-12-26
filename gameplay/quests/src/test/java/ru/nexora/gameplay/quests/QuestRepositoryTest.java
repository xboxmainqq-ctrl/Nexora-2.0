package ru.nexora.gameplay.quests;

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
import static ru.nexora.gameplay.quests.QuestCatalog.*;
import static ru.nexora.gameplay.quests.QuestRepository.*;

class QuestRepositoryTest {
    @TempDir Path temp;
    private static QuestRepository setup(SqliteDatabaseService db,UUID... ids)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        for(UUID id:ids)new PlayerRepository(db).loadOrCreate(id,"Player").get();
        QuestRepository repo=new QuestRepository(db);repo.initialize().get();return repo;
    }
    private static List<Signal> actions(UUID id,Kind kind,int n,String day){
        List<Signal> s=new ArrayList<>();for(int i=0;i<n;i++)s.add(new Progress(id,kind,day));return s;
    }
    private static Status find(List<Status> list,String id){return list.stream().filter(s->s.quest().id().equals(id)).findFirst().orElseThrow();}

    @Test void storylineIsSequentialAndClaimsAreExactlyOnceAcrossRestart()throws Exception{
        Path file=temp.resolve("story.db");UUID id=UUID.randomUUID();String day=today();
        try(var db=new SqliteDatabaseService(file)){
            QuestRepository repo=setup(db,id);
            repo.apply(actions(id,Kind.ORE,150,day)).get(); // progress before the first chapter counts
            assertEquals(Claim.LOCKED,repo.claim(id,byId("s2"),day).get());
            assertEquals(Claim.NOT_READY,repo.claim(id,byId("s1"),day).get());
            repo.apply(actions(id,Kind.WOOD,12,day)).get();
            var a=repo.claim(id,byId("s1"),day);var b=repo.claim(id,byId("s1"),day);
            assertEquals(Claim.ACCEPTED,a.get());assertEquals(Claim.ALREADY_CLAIMED,b.get());
            assertEquals(Claim.ACCEPTED,repo.claim(id,byId("s2"),day).get());
            assertEquals(80,find(repo.read(id,Track.STORY,day).get(),"s6").progress());
            assertEquals(280,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            var wallet=new GameplayRepository(db).wallet(id).get();assertEquals(5,wallet.coins());assertEquals(1,wallet.keys());
        }
        try(var db=new SqliteDatabaseService(file)){
            QuestRepository repo=setup(db,id);
            assertEquals(Claim.ALREADY_CLAIMED,repo.claim(id,byId("s2"),day).get());
            assertEquals(280,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }

    @Test void dailyBonusRequiresAllClaimsAndExpiresAtUtcBoundary()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("daily.db"))){
            UUID id=UUID.randomUUID();QuestRepository repo=setup(db,id);
            String day=today();String old=LocalDate.parse(day).minusDays(1).toString();
            assertEquals(Claim.EXPIRED,repo.claim(id,byId("d1"),old).get());
            for(Quest q:DAILY)if(q.kind()!=Kind.ALL)repo.apply(actions(id,q.kind(),q.goal(),day)).get();
            assertEquals(Claim.NOT_READY,repo.claim(id,byId("bonus"),day).get());
            for(Quest q:DAILY)if(q.kind()!=Kind.ALL)assertEquals(Claim.ACCEPTED,repo.claim(id,q,day).get());
            assertEquals(Claim.ACCEPTED,repo.claim(id,byId("bonus"),day).get());
            assertEquals(Claim.ALREADY_CLAIMED,repo.claim(id,byId("bonus"),day).get());
            assertEquals(850,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            var w=new GameplayRepository(db).wallet(id).get();assertEquals(13,w.coins());assertEquals(1,w.keys());
            repo.apply(actions(id,Kind.WOOD,20,old)).get();
            repo.prune(day).get();
            assertEquals(0,find(repo.read(id,Track.DAILY,old).get(),"d1").progress());
            assertEquals(24,find(repo.read(id,Track.DAILY,day).get(),"d1").progress());
            assertEquals(12,find(repo.read(id,Track.STORY,day).get(),"s1").progress());
        }
    }

    @Test void placedBlocksAreNotCountedAndCoordinatesCannotBeReusedThatDay()throws Exception{
        Path file=temp.resolve("placed.db");UUID one=UUID.randomUUID(),two=UUID.randomUUID();String day=today();
        Position a=new Position("world",0,10,5),b=new Position("world",0,10,6),c=new Position("world2",0,10,5);
        try(var db=new SqliteDatabaseService(file)){
            QuestRepository repo=setup(db,one,two);
            repo.apply(List.of(new Placement(a),new Break(b,one,Kind.WOOD,day),new Placement(c))).get();
        }
        try(var db=new SqliteDatabaseService(file)){
            QuestRepository repo=setup(db,one,two);
            repo.apply(List.of(new Break(a,two,Kind.WOOD,day),
                    new Break(b,two,Kind.WOOD,day),new Placement(b),new Break(b,one,Kind.WOOD,day),
                    new Break(c,null,Kind.WOOD,day))).get();
            assertEquals(1,find(repo.read(one,Track.DAILY,day).get(),"d1").progress());
            assertEquals(0,find(repo.read(two,Track.DAILY,day).get(),"d1").progress());
            repo.apply(List.of(new Break(c,two,Kind.WOOD,day))).get();
            assertEquals(1,find(repo.read(two,Track.DAILY,day).get(),"d1").progress());
        }
    }

    @Test void walletFailureRollsBackClaimAndMoneyAndCanBeRetried()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            UUID id=UUID.randomUUID();QuestRepository repo=setup(db,id);String day=today();
            repo.apply(actions(id,Kind.WOOD,12,day)).get();
            var wallet=new GameplayRepository(db);
            db.execute(c->{try(var p=c.prepareStatement("INSERT INTO nx_gameplay_wallet(uuid,coins) VALUES (?,1000000000)")){
                p.setString(1,id.toString());p.executeUpdate();
            }}).get();
            assertThrows(ExecutionException.class,()->repo.claim(id,byId("s1"),day).get());
            assertEquals(0,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            assertFalse(find(repo.read(id,Track.STORY,day).get(),"s1").claimed());
            db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=0 WHERE uuid=?")){
                p.setString(1,id.toString());p.executeUpdate();
            }}).get();
            assertEquals(Claim.ACCEPTED,repo.claim(id,byId("s1"),day).get());
            assertEquals(100,new PlayerRepository(db).find(id).get().orElseThrow().balance());
            assertEquals(2,wallet.wallet(id).get().coins());
            db.execute(c->{try(var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM nx_economy_transactions WHERE description LIKE 'QUEST:%'")){
                assertTrue(r.next());assertEquals(1,r.getInt(1));
            }}).get();
        }
    }
}
