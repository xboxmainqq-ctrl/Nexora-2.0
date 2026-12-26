package ru.nexora.players.storage;
import ru.nexora.api.database.DatabaseService;
import ru.nexora.players.model.RankDefinition;
import java.sql.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;
import java.security.SecureRandom;

public final class GameplayRepository {
 public record Wallet(long coins,long keys,int crops,int claimed,Map<String,Boolean> cosmetics){}
 public record Reward(String message,boolean rankChanged){}
 public record CaseEntry(String type,String reward,String date){}
 public enum CaseType {
  CLASSIC(1), TREASURY(2), PRIVILEGE(4), NXCOINS(2);
  public final int cost;
  CaseType(int cost){this.cost=cost;}
 }
 private static final int[] GOALS={16,64,160}, MONEY={50,200,600}, COINS={3,8,15}, KEYS={1,1,2};
 private final DatabaseService db;private final java.util.function.IntUnaryOperator rng;
 public GameplayRepository(DatabaseService db){this(db,new SecureRandom()::nextInt);}
 GameplayRepository(DatabaseService db,java.util.function.IntUnaryOperator rng){this.db=db;this.rng=rng;}
 @FunctionalInterface private interface Work<T>{T run(Connection c)throws Exception;}
 private <T> CompletableFuture<T> transaction(Work<T> work){
  CompletableFuture<T> result=new CompletableFuture<>();
  db.execute(c->{c.setAutoCommit(false);T value;try{value=work.run(c);c.commit();}catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}result.complete(value);})
    .exceptionally(e->{result.completeExceptionally(e);return null;});return result;
 }
 private void ensure(Connection c,UUID id)throws SQLException{
  try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gameplay_wallet(uuid) VALUES (?)")){p.setString(1,id.toString());p.executeUpdate();}
  try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_farmer_day(uuid,day) VALUES (?,date('now'))")){p.setString(1,id.toString());p.executeUpdate();}
 }
 private Wallet read(Connection c,UUID id)throws SQLException{
  ensure(c,id);long coins,keys;int crops,claimed;Map<String,Boolean> cosmetics=new HashMap<>();
  try(PreparedStatement p=c.prepareStatement("SELECT coins,keys FROM nx_gameplay_wallet WHERE uuid=?")){p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){r.next();coins=r.getLong(1);keys=r.getLong(2);}}
  try(PreparedStatement p=c.prepareStatement("SELECT crops,claimed FROM nx_farmer_day WHERE uuid=? AND day=date('now')")){p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){r.next();crops=r.getInt(1);claimed=r.getInt(2);}}
  try(PreparedStatement p=c.prepareStatement("SELECT sku,claimed FROM nx_cosmetics WHERE uuid=?")){p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){while(r.next())cosmetics.put(r.getString(1),r.getInt(2)!=0);}}
  return new Wallet(coins,keys,crops,claimed,Map.copyOf(cosmetics));
 }
 public CompletableFuture<Wallet> wallet(UUID id){return transaction(c->read(c,id));}
 /** Read-only balance for HUD refresh; does not create daily farmer rows. */
 public CompletableFuture<Long> coins(UUID id){
  CompletableFuture<Long> result=new CompletableFuture<>();
  db.execute(c->{try(PreparedStatement p=c.prepareStatement("SELECT coins FROM nx_gameplay_wallet WHERE uuid=?")){
   p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){result.complete(r.next()?r.getLong(1):0L);}
  }}).exceptionally(e->{result.completeExceptionally(e);return null;});return result;
 }
 private void change(Connection c,UUID id,long coins,long keys)throws SQLException{
  ensure(c,id);
  try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=coins+?,keys=keys+? WHERE uuid=? AND coins+? BETWEEN 0 AND 1000000000 AND keys+? BETWEEN 0 AND 1000000")){
   p.setLong(1,coins);p.setLong(2,keys);p.setString(3,id.toString());p.setLong(4,coins);p.setLong(5,keys);if(p.executeUpdate()!=1)throw new IllegalStateException("Нет нужного количества NXCoins/ключей либо лимит кошелька");
  }
 }
 private void normal(Connection c,UUID id,long amount,String token)throws SQLException{
  try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
   p.setLong(1,amount);p.setString(2,id.toString());p.setLong(3,Long.MAX_VALUE-amount);if(p.executeUpdate()!=1)throw new IllegalStateException("Профиль недоступен");
  }
  try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
   p.setString(1,id.toString());p.setLong(2,amount);p.setString(3,token);p.executeUpdate();
  }
 }
 public CompletableFuture<Void> harvest(UUID id,int crops){if(crops<=0||crops>10000)return CompletableFuture.failedFuture(new IllegalArgumentException());
  return transaction(c->{ensure(c,id);try(PreparedStatement p=c.prepareStatement("UPDATE nx_farmer_day SET crops=MIN(10000,crops+?) WHERE uuid=? AND day=date('now')")){p.setInt(1,crops);p.setString(2,id.toString());p.executeUpdate();}return null;});
 }
 public CompletableFuture<Reward> claimFarm(UUID id,int index){if(index<0||index>=GOALS.length)return CompletableFuture.failedFuture(new IllegalArgumentException());
  return transaction(c->{Wallet w=read(c,id);int mask=1<<index;if(w.crops()<GOALS[index]||(w.claimed()&mask)!=0)throw new IllegalStateException("Задание не выполнено или награда уже получена");
   try(PreparedStatement p=c.prepareStatement("UPDATE nx_farmer_day SET claimed=claimed|? WHERE uuid=? AND day=date('now')")){p.setInt(1,mask);p.setString(2,id.toString());p.executeUpdate();}
   normal(c,id,MONEY[index],"FARM_QUEST:"+UUID.randomUUID());change(c,id,COINS[index],KEYS[index]);
   return new Reward("+"+MONEY[index]+" монет, +"+COINS[index]+" NXCoins, +"+KEYS[index]+" ключ",false);
  });
 }
 public CompletableFuture<Void> grant(UUID id,long coins,long keys){
  if(coins<0||keys<0||coins>1000000||keys>10000||coins+keys==0)return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid grant"));
  return transaction(c->{change(c,id,coins,keys);return null;});
 }
 /** Legacy API for existing integrations. Current UI exposes the three 0.6 crate types only. */
 public CompletableFuture<Reward> openCase(UUID id){return openCase(id,CaseType.CLASSIC);}
 public CompletableFuture<Reward> openCase(UUID id,CaseType type){Objects.requireNonNull(type);return transaction(c->{
  try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM nx_players WHERE uuid=?")){
   p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalStateException("Профиль недоступен");}
  }
  change(c,id,0,-type.cost);
  CaseCatalog.Prize prize=CaseCatalog.choose(type,rng.applyAsInt(CaseCatalog.SCALE));
  String reward;boolean rank=false;String token="CASE:"+type.name()+":"+UUID.randomUUID();
  switch(prize.kind()){
   case MONEY->{normal(c,id,prize.amount(),token);reward=prize.amount()+" монет";}
   case NXCOINS->{change(c,id,prize.amount(),0);reward=prize.amount()+" NXCoins";}
   case RANK->{
    String next=prize.rank(),current="default";Instant expiry=null,now=Instant.now(),grantUntil=now.plus(Duration.ofDays(CaseCatalog.RANK_DAYS));
    try(PreparedStatement p=c.prepareStatement("SELECT rank_key,expires_at FROM nx_player_ranks WHERE player_uuid=?")){
     p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){if(r.next()){
      current=r.getString(1).toLowerCase(Locale.ROOT);String e=r.getString(2);if(e!=null)expiry=Instant.parse(e);
     }}
    }
    boolean active=expiry==null||expiry.isAfter(now);
    int currentOrder=CaseCatalog.donorOrder(current),nextOrder=CaseCatalog.donorOrder(next);
    // Never destroy a permanent grant, shorten a longer-lived one, downgrade an active rank, or overwrite staff/unknown rank data.
    boolean preserve=RankDefinition.get(current).administrative()||currentOrder<0||
       (active&&currentOrder>0&&(currentOrder>=nextOrder||expiry==null||expiry.isAfter(grantUntil)));
    if(preserve){
     change(c,id,prize.fallback(),0);
     reward=next.toUpperCase(Locale.ROOT)+" → "+prize.fallback()+" NXCoins (ранг сохранён)";
    }else{
     try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_player_ranks(player_uuid,rank_key,expires_at,assigned_by) VALUES (?,?,?,'NEXORA_CASE') ON CONFLICT(player_uuid) DO UPDATE SET rank_key=excluded.rank_key,expires_at=excluded.expires_at,assigned_by=excluded.assigned_by,updated_at=CURRENT_TIMESTAMP")){
      p.setString(1,id.toString());p.setString(2,next);p.setString(3,grantUntil.toString());p.executeUpdate();
     }
     rank=true;reward=next.toUpperCase(Locale.ROOT)+" на "+CaseCatalog.RANK_DAYS+" дней";
    }
   }
   default->throw new IllegalStateException("Unknown reward");
  }
  try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_case_history(id,uuid,reward) VALUES (?,?,?)")){
   p.setString(1,token);p.setString(2,id.toString());p.setString(3,reward);p.executeUpdate();
  }return new Reward(reward,rank);
 });}
 public CompletableFuture<List<CaseEntry>> caseHistory(UUID id){return transaction(c->{
  List<CaseEntry> result=new ArrayList<>();
  try(PreparedStatement p=c.prepareStatement("SELECT id,reward,created_at FROM nx_case_history WHERE uuid=? AND id LIKE 'CASE:%' ORDER BY created_at DESC,rowid DESC LIMIT 10")){
   p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){while(r.next()){
    String[] token=r.getString(1).split(":");result.add(new CaseEntry(token.length==3?token[1]:"CLASSIC",r.getString(2),r.getString(3)));
   }}
  }return List.copyOf(result);
 });}
 public CompletableFuture<Boolean> dailyClaimed(UUID id){return transaction(c->{
  String token="DAILY:"+id+":"+LocalDate.now(ZoneOffset.UTC);
  try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM nx_case_history WHERE id=?")){p.setString(1,token);try(ResultSet r=p.executeQuery()){return r.next();}}
 });}
 public CompletableFuture<Reward> claimDaily(UUID id){return transaction(c->{
  String token="DAILY:"+id+":"+LocalDate.now(ZoneOffset.UTC);
  try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_case_history(id,uuid,reward) VALUES(?,?,?)")){
   p.setString(1,token);p.setString(2,id.toString());p.setString(3,"100 монет + 2 NXCoins");
   if(p.executeUpdate()!=1)throw new IllegalStateException("Daily reward already claimed");
  }
  normal(c,id,100,token);change(c,id,2,0);return new Reward("100 монет + 2 NXCoins",false);
 });}
 public CompletableFuture<Void> buyCosmetic(UUID id,String sku,long cost){
  if(!Set.of("spark","crown","feather").contains(sku)||cost<=0||cost>1000)return CompletableFuture.failedFuture(new IllegalArgumentException());
  return transaction(c->{Wallet w=read(c,id);if(w.cosmetics().containsKey(sku))throw new IllegalStateException("Уже куплено");
   change(c,id,-cost,0);try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_cosmetics(uuid,sku) VALUES (?,?)")){p.setString(1,id.toString());p.setString(2,sku);p.executeUpdate();}return null;});
 }
 public CompletableFuture<Void> claimCosmetic(UUID id,String sku){return transaction(c->{
  try(PreparedStatement p=c.prepareStatement("UPDATE nx_cosmetics SET claimed=1 WHERE uuid=? AND sku=? AND claimed=0")){
   p.setString(1,id.toString());p.setString(2,sku);if(p.executeUpdate()!=1)throw new IllegalStateException("Нет предмета для выдачи");}return null;});
 }
}
