package ru.nexora.players.storage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutionException;
import static org.junit.jupiter.api.Assertions.*;

class GameplayRepositoryTest {
 @TempDir Path temp;
 private void migrate(SqliteDatabaseService db)throws Exception{new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();}
 @Test void hudCoinsReadDoesNotCreateRows()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("hud.db"))){
   migrate(db);UUID id=UUID.randomUUID();new PlayerRepository(db).loadOrCreate(id,"Hud").get();
   var game=new GameplayRepository(db);assertEquals(0L,game.coins(id).get());
   db.execute(c->{try(var s=c.prepareStatement("SELECT COUNT(*) FROM nx_gameplay_wallet WHERE uuid=?")){
    s.setString(1,id.toString());try(var rows=s.executeQuery()){assertTrue(rows.next());assertEquals(0,rows.getInt(1));}
   }}).get();
   game.grant(id,42,0).get();assertEquals(42L,game.coins(id).get());
  }
 }
 @Test void questsAndCoinsPersistWithoutDuplicateClaims()throws Exception{
  Path file=temp.resolve("game.db");UUID id=UUID.randomUUID();
  try(var db=new SqliteDatabaseService(file)){
   migrate(db);var profiles=new PlayerRepository(db);profiles.loadOrCreate(id,"Farmer").get();var game=new GameplayRepository(db);
   assertThrows(ExecutionException.class,()->game.claimFarm(id,0).get());
   game.harvest(id,64).get();game.claimFarm(id,0).get();
   assertThrows(ExecutionException.class,()->game.claimFarm(id,0).get());
   game.claimFarm(id,1).get();
   var w=game.wallet(id).get();assertEquals(11,w.coins());assertEquals(2,w.keys());assertEquals(3,w.claimed());assertEquals(250,profiles.find(id).get().orElseThrow().balance());
  }
  try(var db=new SqliteDatabaseService(file)){
   migrate(db);var game=new GameplayRepository(db);assertEquals(2,game.wallet(id).get().keys());assertThrows(ExecutionException.class,()->game.claimFarm(id,1).get());
  }
 }
 @Test void keysConsumedOnceAndStaffRankNeverOverwritten()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("cases.db"))){
   migrate(db);UUID id=UUID.randomUUID();new PlayerRepository(db).loadOrCreate(id,"Owner").get();
   RankRepository ranks=new RankRepository(db);ranks.assign(id,"owner",null,"test").get();GameplayRepository game=new GameplayRepository(db);
   assertThrows(ExecutionException.class,()->game.openCase(id).get());
   game.grant(id,0,1).get();var result=game.openCase(id).get();assertFalse(result.rankChanged());assertEquals("owner",ranks.find(id).get().orElseThrow().rankKey());assertEquals(0,game.wallet(id).get().keys());
   assertThrows(ExecutionException.class,()->game.openCase(id).get());
  }
 }
 @Test void caseVariantsDeductExactCostAndKeepHistory()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("case-types.db"))){
   migrate(db);UUID id=UUID.randomUUID();var profiles=new PlayerRepository(db);profiles.loadOrCreate(id,"Hunter").get();
   var game=new GameplayRepository(db,bound->99);
   game.grant(id,0,6).get();assertEquals("1000 монет",game.openCase(id,GameplayRepository.CaseType.TREASURY).get().message());
   assertEquals(4,game.wallet(id).get().keys());assertEquals(1000,profiles.find(id).get().orElseThrow().balance());
   assertTrue(game.openCase(id,GameplayRepository.CaseType.PRIVILEGE).get().rankChanged());
   assertEquals("hero",new RankRepository(db).find(id).get().orElseThrow().rankKey());assertEquals(0,game.wallet(id).get().keys());
   assertThrows(ExecutionException.class,()->game.openCase(id,GameplayRepository.CaseType.TREASURY).get());
   var history=game.caseHistory(id).get();assertEquals(2,history.size());assertEquals("PRIVILEGE",history.get(0).type());assertEquals("TREASURY",history.get(1).type());
   game.grant(id,0,4).get();assertFalse(game.openCase(id,GameplayRepository.CaseType.PRIVILEGE).get().rankChanged());assertEquals(45,game.wallet(id).get().coins());
  }
 }
 @Test void dailyGiftIsAtomicAndDoesNotPolluteCaseHistory()throws Exception{
  Path file=temp.resolve("daily.db");UUID id=UUID.randomUUID();
  try(var db=new SqliteDatabaseService(file)){
   migrate(db);new PlayerRepository(db).loadOrCreate(id,"Daily").get();var game=new GameplayRepository(db);
   assertFalse(game.dailyClaimed(id).get());game.claimDaily(id).get();assertTrue(game.dailyClaimed(id).get());
   assertThrows(ExecutionException.class,()->game.claimDaily(id).get());assertEquals(2,game.wallet(id).get().coins());
   assertEquals(100,new PlayerRepository(db).find(id).get().orElseThrow().balance());assertTrue(game.caseHistory(id).get().isEmpty());
  }
  try(var db=new SqliteDatabaseService(file)){migrate(db);var game=new GameplayRepository(db);assertTrue(game.dailyClaimed(id).get());assertThrows(ExecutionException.class,()->game.claimDaily(id).get());}
 }
 @Test void cosmeticBuyAndClaimAreSingleUse()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("cosmetic.db"))){
   migrate(db);UUID id=UUID.randomUUID();new PlayerRepository(db).loadOrCreate(id,"Cosmetic").get();var game=new GameplayRepository(db);
   assertThrows(ExecutionException.class,()->game.buyCosmetic(id,"spark",25).get());game.grant(id,30,0).get();game.buyCosmetic(id,"spark",25).get();
   assertEquals(5,game.wallet(id).get().coins());assertThrows(ExecutionException.class,()->game.buyCosmetic(id,"spark",25).get());game.claimCosmetic(id,"spark").get();
   assertTrue(game.wallet(id).get().cosmetics().get("spark"));assertThrows(ExecutionException.class,()->game.claimCosmetic(id,"spark").get());
  }
 }
}
