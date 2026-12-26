package ru.nexora.gameplay.dungeons;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;

final class DungeonRepository {
    static final int ENTRY_COOLDOWN=15*60,WIN_COOLDOWN=30*60, DAILY_LIMIT=2;
    static final long MONEY=250,COINS=3,KEYS=1;
    private final DatabaseService db;private final Clock clock;
    record Origin(String level,double x,double y,double z,float yaw,float pitch){}
    record Stored(UUID player,String token,Origin origin,String state,long deadline){}
    record Profile(int wins,int attempts,int dailyWins,long cooldownUntil,Stored recovery){}
    enum Result { OK, ACTIVE, NO_ACTIVE, STALE, COOLDOWN, LIMIT, EXPIRED, NOT_RUNNING, ALREADY }
    record Begin(Result result,Stored run){}
    DungeonRepository(DatabaseService db){this(db,Clock.systemUTC());}
    DungeonRepository(DatabaseService db,Clock clock){this.db=Objects.requireNonNull(db);this.clock=Objects.requireNonNull(clock);}
    long now(){return clock.instant().getEpochSecond();}
    String day(){return clock.instant().atZone(ZoneOffset.UTC).toLocalDate().toString();}
    @FunctionalInterface interface Work<T>{T run(Connection c)throws Exception;}
    private <T> CompletableFuture<T> tx(Work<T> work){
        CompletableFuture<T> future=new CompletableFuture<>();
        db.execute(c->{c.setAutoCommit(false);T value;try{value=work.run(c);c.commit();}catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}future.complete(value);})
          .exceptionally(e->{future.completeExceptionally(e);return null;});
        return future;
    }
    CompletableFuture<Void> initialize(){return tx(c->{
        try(Statement s=c.createStatement()){
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_dungeon_profile(uuid TEXT PRIMARY KEY,wins INTEGER NOT NULL DEFAULT 0,attempts INTEGER NOT NULL DEFAULT 0,next_at INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_dungeon_daily(uuid TEXT NOT NULL,day TEXT NOT NULL,wins INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(uuid,day))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_dungeon_recovery(uuid TEXT PRIMARY KEY,token TEXT NOT NULL,state TEXT NOT NULL,level TEXT NOT NULL,x REAL NOT NULL,y REAL NOT NULL,z REAL NOT NULL,yaw REAL NOT NULL,pitch REAL NOT NULL,deadline INTEGER NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_dungeon_rewards(token TEXT PRIMARY KEY,uuid TEXT NOT NULL,day TEXT NOT NULL)");
        }return null;
    });}
    CompletableFuture<Void> prune(){return tx(c->{
        try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_dungeon_daily WHERE day<>?")){p.setString(1,day());p.executeUpdate();}
        return null;
    });}
    private void profile(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_dungeon_profile(uuid) VALUES (?)")){p.setString(1,id.toString());p.executeUpdate();}
    }
    private void day(Connection c,UUID id,String day)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_dungeon_daily(uuid,day) VALUES (?,?)")){p.setString(1,id.toString());p.setString(2,day);p.executeUpdate();}
    }
    private Stored stored(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT token,state,level,x,y,z,yaw,pitch,deadline FROM nx_dungeon_recovery WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){
                if(!r.next())return null;
                return new Stored(id,r.getString(1),new Origin(r.getString(3),r.getDouble(4),r.getDouble(5),r.getDouble(6),r.getFloat(7),r.getFloat(8)),r.getString(2),r.getLong(9));
            }
        }
    }
    private Profile read(Connection c,UUID id)throws SQLException{
        int wins=0,attempts=0,daily=0;long next=0;
        try(PreparedStatement p=c.prepareStatement("SELECT wins,attempts,next_at FROM nx_dungeon_profile WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){if(r.next()){wins=r.getInt(1);attempts=r.getInt(2);next=r.getLong(3);}}
        }
        try(PreparedStatement p=c.prepareStatement("SELECT wins FROM nx_dungeon_daily WHERE uuid=? AND day=?")){
            p.setString(1,id.toString());p.setString(2,day());try(ResultSet r=p.executeQuery()){if(r.next())daily=r.getInt(1);}
        }
        return new Profile(wins,attempts,daily,next,stored(c,id));
    }
    CompletableFuture<Profile> read(UUID id){return tx(c->read(c,id));}
    CompletableFuture<Begin> begin(UUID id,Origin origin,int timeout){
        return tx(c->{
            Profile profile=read(c,id);
            if(profile.recovery!=null)return new Begin(Result.ACTIVE,profile.recovery);
            if(profile.cooldownUntil>now())return new Begin(Result.COOLDOWN,null);
            if(profile.dailyWins>=DAILY_LIMIT)return new Begin(Result.LIMIT,null);
            if(origin==null||origin.level==null||origin.level.isBlank()||!Double.isFinite(origin.x)||!Double.isFinite(origin.y)||!Double.isFinite(origin.z))throw new IllegalArgumentException("Invalid return origin");
            String token=UUID.randomUUID().toString();long deadline=now()+timeout;
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_dungeon_recovery(uuid,token,state,level,x,y,z,yaw,pitch,deadline) VALUES (?,?,'prepared',?,?,?,?,?,?,?)")){
                p.setString(1,id.toString());p.setString(2,token);p.setString(3,origin.level);p.setDouble(4,origin.x);p.setDouble(5,origin.y);p.setDouble(6,origin.z);p.setFloat(7,origin.yaw);p.setFloat(8,origin.pitch);p.setLong(9,deadline);p.executeUpdate();
            }
            return new Begin(Result.OK,new Stored(id,token,origin,"prepared",deadline));
        });
    }
    CompletableFuture<Result> confirm(UUID id,String token){return tx(c->{
        Stored run=stored(c,id);if(run==null)return Result.NO_ACTIVE;
        if(!run.token.equals(token))return Result.STALE;
        if(!run.state.equals("prepared"))return Result.NOT_RUNNING;
        if(now()>=run.deadline)return Result.EXPIRED;
        Profile p=read(c,id);if(p.cooldownUntil>now())return Result.COOLDOWN;if(p.dailyWins>=DAILY_LIMIT)return Result.LIMIT;
        profile(c,id);
        try(PreparedStatement s=c.prepareStatement("UPDATE nx_dungeon_profile SET attempts=MIN(1000000000,attempts+1),next_at=? WHERE uuid=?")){
            s.setLong(1,now()+ENTRY_COOLDOWN);s.setString(2,id.toString());s.executeUpdate();
        }
        try(PreparedStatement s=c.prepareStatement("UPDATE nx_dungeon_recovery SET state='running' WHERE uuid=? AND token=?")){
            s.setString(1,id.toString());s.setString(2,token);s.executeUpdate();
        }return Result.OK;
    });}
    CompletableFuture<Result> reward(UUID id,String token){return reward(id,token,now());}
    CompletableFuture<Result> reward(UUID id,String token,long completedAt){return tx(c->{
        Stored run=stored(c,id);if(run==null)return Result.NO_ACTIVE;
        if(!run.token.equals(token))return Result.STALE;
        if(run.state.equals("won"))return Result.ALREADY;
        if(!run.state.equals("running"))return Result.NOT_RUNNING;
        if(completedAt>=run.deadline||completedAt>now())return Result.EXPIRED;
        String day=Instant.ofEpochSecond(completedAt).atZone(ZoneOffset.UTC).toLocalDate().toString();day(c,id,day);
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_dungeon_daily SET wins=wins+1 WHERE uuid=? AND day=? AND wins<?")){
            p.setString(1,id.toString());p.setString(2,day);p.setInt(3,DAILY_LIMIT);if(p.executeUpdate()!=1)return Result.LIMIT;
        }
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_dungeon_rewards(token,uuid,day) VALUES (?,?,?)")){
            p.setString(1,token);p.setString(2,id.toString());p.setString(3,day);p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
            p.setLong(1,MONEY);p.setString(2,id.toString());p.setLong(3,Long.MAX_VALUE-MONEY);if(p.executeUpdate()!=1)throw new SQLException("Player profile absent or balance full");
        }
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
            p.setString(1,id.toString());p.setLong(2,MONEY);p.setString(3,"DUNGEON:"+token);p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gameplay_wallet(uuid) VALUES (?)")){
            p.setString(1,id.toString());p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=coins+?,keys=keys+? WHERE uuid=? AND coins+?<=1000000000 AND keys+?<=1000000")){
            p.setLong(1,COINS);p.setLong(2,KEYS);p.setString(3,id.toString());p.setLong(4,COINS);p.setLong(5,KEYS);
            if(p.executeUpdate()!=1)throw new SQLException("Wallet full");
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_dungeon_profile SET wins=MIN(1000000000,wins+1),next_at=MAX(next_at,?) WHERE uuid=?")){
            p.setLong(1,now()+WIN_COOLDOWN);p.setString(2,id.toString());p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_dungeon_recovery SET state='won' WHERE uuid=? AND token=?")){
            p.setString(1,id.toString());p.setString(2,token);p.executeUpdate();
        }return Result.OK;
    });}
    /** Clear recovery only after the player is confirmed outside our world. A stale token cannot clear another session. */
    CompletableFuture<Boolean> returned(UUID id,String token){return tx(c->{
        try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_dungeon_recovery WHERE uuid=? AND token=?")){
            p.setString(1,id.toString());p.setString(2,token);return p.executeUpdate()==1;
        }
    });}
}
