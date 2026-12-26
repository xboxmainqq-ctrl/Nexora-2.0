package ru.nexora.players.storage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.time.*;
import ru.nexora.players.model.RankDefinition;
import static ru.nexora.players.storage.GameplayRepository.CaseType;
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
   var game=new GameplayRepository(db,bound->bound-1);
   game.grant(id,0,6).get();assertEquals("1000000 монет",game.openCase(id,GameplayRepository.CaseType.TREASURY).get().message());
   assertEquals(4,game.wallet(id).get().keys());assertEquals(1000000,profiles.find(id).get().orElseThrow().balance());
   assertTrue(game.openCase(id,GameplayRepository.CaseType.PRIVILEGE).get().rankChanged());
   assertEquals("nexus",new RankRepository(db).find(id).get().orElseThrow().rankKey());assertEquals(0,game.wallet(id).get().keys());
   assertThrows(ExecutionException.class,()->game.openCase(id,GameplayRepository.CaseType.TREASURY).get());
   var history=game.caseHistory(id).get();assertEquals(2,history.size());assertEquals("PRIVILEGE",history.get(0).type());assertEquals("TREASURY",history.get(1).type());
   game.grant(id,0,4).get();assertFalse(game.openCase(id,GameplayRepository.CaseType.PRIVILEGE).get().rankChanged());assertEquals(1000,game.wallet(id).get().coins());
  }
 }
 @Test void allCaseWeightsAndBoundariesAreExact(){
  for(CaseType type:CaseType.values()){
   var expected=CaseCatalog.prizes(type);Map<CaseCatalog.Prize,Integer> actual=new HashMap<>();
   for(int roll=0;roll<CaseCatalog.SCALE;roll++)actual.merge(CaseCatalog.choose(type,roll),1,Integer::sum);
   assertEquals(expected.size(),actual.size());
   for(var prize:expected)assertEquals(prize.points(),actual.get(prize));
   assertThrows(IllegalArgumentException.class,()->CaseCatalog.choose(type,-1));
   assertThrows(IllegalArgumentException.class,()->CaseCatalog.choose(type,CaseCatalog.SCALE));
  }
  Set<String> donors=new HashSet<>();
  RankDefinition.all().forEach((key,rank)->{if(!key.equals("default")&&!rank.administrative())donors.add(key);});
  var privilege=CaseCatalog.prizes(CaseType.PRIVILEGE);
  assertEquals(donors,privilege.stream().map(CaseCatalog.Prize::rank).collect(java.util.stream.Collectors.toSet()));
  assertEquals(10,privilege.size());
  for(int i=1;i<privilege.size();i++)assertTrue(privilege.get(i-1).points()>privilege.get(i).points());
  assertTrue(privilege.stream().allMatch(p->p.kind()==CaseCatalog.Kind.RANK));
  assertEquals("35%",privilege.getFirst().chance());assertEquals("0,6%",privilege.getLast().chance());
  assertTrue(CaseCatalog.prizes(CaseType.TREASURY).stream().allMatch(p->p.kind()==CaseCatalog.Kind.MONEY&&p.amount()>=5000&&p.amount()<=1000000));
  assertTrue(CaseCatalog.prizes(CaseType.NXCOINS).stream().allMatch(p->p.kind()==CaseCatalog.Kind.NXCOINS&&p.amount()>=100&&p.amount()<=1000));
  assertEquals(5000,CaseCatalog.choose(CaseType.TREASURY,0).amount());
  assertEquals(1000000,CaseCatalog.choose(CaseType.TREASURY,9999).amount());
  assertEquals(100,CaseCatalog.choose(CaseType.NXCOINS,0).amount());
  assertEquals(1000,CaseCatalog.choose(CaseType.NXCOINS,9999).amount());
 }
 @Test void everyDonorRankCanActuallyBeGranted()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("all-ranks.db"))){
   migrate(db);var profiles=new PlayerRepository(db);var ranks=new RankRepository(db);
   int offset=0;
   for(var p:CaseCatalog.prizes(CaseType.PRIVILEGE)){
    int roll=offset;offset+=p.points();UUID id=UUID.randomUUID();profiles.loadOrCreate(id,"Rank"+roll).get();
    var game=new GameplayRepository(db,bound->roll);game.grant(id,0,4).get();Instant before=Instant.now().plus(Duration.ofDays(7));
    assertTrue(game.openCase(id,CaseType.PRIVILEGE).get().rankChanged());
    var assignment=ranks.find(id).get().orElseThrow();
    assertEquals(p.rank(),assignment.rankKey());assertFalse(assignment.expiresAt().isBefore(before));
    assertTrue(assignment.expiresAt().isBefore(before.plusSeconds(5)));
    assertEquals(0,game.wallet(id).get().keys());assertEquals(1,game.caseHistory(id).get().size());
   }
  }
 }
 @Test void privilegeCrateNeverShortensPurchasedOrStaffRanks()throws Exception{
  try(var db=new SqliteDatabaseService(temp.resolve("preserve.db"))){
   migrate(db);var profiles=new PlayerRepository(db);var ranks=new RankRepository(db);
   var game=new GameplayRepository(db,bound->bound-1); // highest possible roll
   for(String current:List.of("owner","vip","hero","nexus")){
    UUID id=UUID.randomUUID();profiles.loadOrCreate(id,"Held"+current).get();
    Instant old=current.equals("hero")?Instant.now().plus(Duration.ofDays(20)):null;
    ranks.assign(id,current,old,"purchase").get();game.grant(id,0,4).get();
    assertFalse(game.openCase(id,CaseType.PRIVILEGE).get().rankChanged());
    var held=ranks.find(id).get().orElseThrow();assertEquals(current,held.rankKey());assertEquals(old,held.expiresAt());assertEquals(1000,game.wallet(id).get().coins());
   }
   UUID lower=UUID.randomUUID();profiles.loadOrCreate(lower,"Low").get();ranks.assign(lower,"vip",Instant.now().plusSeconds(120),"test").get();
   game.grant(lower,0,4).get();assertTrue(game.openCase(lower,CaseType.PRIVILEGE).get().rankChanged());assertEquals("nexus",ranks.find(lower).get().orElseThrow().rankKey());
  }
 }
 @Test void nxcoinsAtomicConcurrentOpenAndLegacyHistoryKept()throws Exception{
  Path file=temp.resolve("nxcoins-case.db");UUID id=UUID.randomUUID();
  try(var db=new SqliteDatabaseService(file)){
   migrate(db);new PlayerRepository(db).loadOrCreate(id,"Coins").get();
   var game=new GameplayRepository(db,bound->bound-1);game.grant(id,0,2).get();
   db.execute(c->{try(var p=c.prepareStatement("INSERT INTO nx_case_history(id,uuid,reward) VALUES(?,?,?)")){
    p.setString(1,"CASE:"+UUID.randomUUID());p.setString(2,id.toString());p.setString(3,"Старая награда");p.executeUpdate();
   }}).get();
   var first=game.openCase(id,CaseType.NXCOINS);var second=game.openCase(id,CaseType.NXCOINS);
   assertEquals("1000 NXCoins",first.get().message());assertThrows(ExecutionException.class,second::get);
   assertEquals(1000,game.wallet(id).get().coins());assertEquals(0,game.wallet(id).get().keys());
   var history=game.caseHistory(id).get();assertEquals(2,history.size());assertEquals("NXCOINS",history.get(0).type());assertEquals("CLASSIC",history.get(1).type());
   db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=1000000000,keys=2 WHERE uuid=?")){
    p.setString(1,id.toString());p.executeUpdate();
   }}).get();
   assertThrows(ExecutionException.class,()->game.openCase(id,CaseType.NXCOINS).get());
   assertEquals(2,game.wallet(id).get().keys());assertEquals(1000000000L,game.wallet(id).get().coins());assertEquals(2,game.caseHistory(id).get().size());
  }
  try(var db=new SqliteDatabaseService(file)){
   migrate(db);var game=new GameplayRepository(db);
   assertEquals(2,game.wallet(id).get().keys());assertEquals(2,game.caseHistory(id).get().size());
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
