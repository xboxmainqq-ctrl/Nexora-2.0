package ru.nexora.gameplay.arenaevents;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.UUID;
import java.time.*;
import java.util.concurrent.CompletableFuture;

final class AwardRepository {
    record Award(long money,long keys,boolean duplicate,boolean limited){}
    private final DatabaseService db;
    AwardRepository(DatabaseService db){this.db=db;}
    @FunctionalInterface interface Work<T>{T run(Connection c)throws Exception;}
    private <T> CompletableFuture<T> tx(Work<T> work){
        CompletableFuture<T> result=new CompletableFuture<>();
        db.execute(c->{
            c.setAutoCommit(false);
            T value;
            try{value=work.run(c);c.commit();}catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
            result.complete(value);
        }).exceptionally(e->{result.completeExceptionally(e);return null;});
        return result;
    }
    CompletableFuture<Void> initialize(){return tx(c->{
        try(Statement s=c.createStatement()){
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_arena_event_awards (round_id TEXT PRIMARY KEY,uuid TEXT NOT NULL,mode TEXT NOT NULL,day TEXT NOT NULL,money INTEGER NOT NULL,keys INTEGER NOT NULL)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_arena_event_awards_daily ON nx_arena_event_awards(uuid,day)");
        }return null;
    });}
    CompletableFuture<Award> award(UUID round,RoundState.Mode mode,UUID uuid,Instant at,int cap,boolean solo){return tx(c->{
        String day=at.atZone(ZoneOffset.UTC).toLocalDate().toString();
        try(PreparedStatement p=c.prepareStatement("SELECT money,keys FROM nx_arena_event_awards WHERE round_id=?")){
            p.setString(1,round.toString());
            try(ResultSet r=p.executeQuery()){if(r.next())return new Award(0,0,true,r.getLong(1)==0);}
        }
        boolean soloMystic=solo&&mode==RoundState.Mode.MYSTIC;
        int won,soloWon;
        try(PreparedStatement p=c.prepareStatement("SELECT COUNT(*),COALESCE(SUM(CASE WHEN mode='MYSTIC_SOLO' THEN 1 ELSE 0 END),0) FROM nx_arena_event_awards WHERE uuid=? AND day=? AND money>0")){
            p.setString(1,uuid.toString());p.setString(2,day);try(ResultSet r=p.executeQuery()){r.next();won=r.getInt(1);soloWon=r.getInt(2);}
        }
        boolean limited=won>=Math.clamp(cap,1,5)||soloMystic&&soloWon>=1;
        long money=limited?0:soloMystic?60:mode.money,keys=limited||soloMystic?0:mode.keys;
        if(!limited){
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
                p.setLong(1,money);p.setString(2,uuid.toString());p.setLong(3,Long.MAX_VALUE-money);
                if(p.executeUpdate()!=1)throw new SQLException("Player profile absent or balance full");
            }
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
                p.setString(1,uuid.toString());p.setLong(2,money);p.setString(3,"ARENA_EVENT:"+mode.name()+":"+round);p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gameplay_wallet(uuid) VALUES (?)")){
                p.setString(1,uuid.toString());p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET keys=keys+? WHERE uuid=? AND keys+? BETWEEN 0 AND 1000000")){
                p.setLong(1,keys);p.setString(2,uuid.toString());p.setLong(3,keys);
                if(p.executeUpdate()!=1)throw new SQLException("Wallet full");
            }
        }
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_arena_event_awards(round_id,uuid,mode,day,money,keys) VALUES (?,?,?,?,?,?)")){
            p.setString(1,round.toString());p.setString(2,uuid.toString());p.setString(3,soloMystic?"MYSTIC_SOLO":mode.name());p.setString(4,day);p.setLong(5,money);p.setLong(6,keys);p.executeUpdate();
        }
        return new Award(money,keys,false,limited);
    });}
}
