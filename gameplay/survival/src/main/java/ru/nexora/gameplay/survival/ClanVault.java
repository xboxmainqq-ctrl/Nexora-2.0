package ru.nexora.gameplay.survival;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** All value movement uses the same SQLite transaction and player ledger as the foundation. */
final class ClanVault {
    static final long LIMIT=1_000_000_000L;
    private final DatabaseService db;
    ClanVault(DatabaseService db){this.db=db;}
    CompletableFuture<Void> initialize(){return db.execute(c->{try(Statement s=c.createStatement()){
        s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_clan_vault (clan_id TEXT PRIMARY KEY NOT NULL,balance INTEGER NOT NULL CHECK(balance>=0 AND balance<=1000000000))");
        s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_clan_vault_log (token TEXT PRIMARY KEY NOT NULL,clan_id TEXT NOT NULL,player_uuid TEXT NOT NULL,delta INTEGER NOT NULL)");
    }});}
    CompletableFuture<Long> balance(UUID clan){
        AtomicLong result=new AtomicLong();
        return db.execute(c->result.set(read(c,clan))).thenApply(v->result.get());
    }
    private static long read(Connection c,UUID clan)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT balance FROM nx_clan_vault WHERE clan_id=?")){
            p.setString(1,clan.toString());try(ResultSet r=p.executeQuery()){return r.next()?r.getLong(1):0;}
        }
    }
    /** positive delta means deposit into clan; negative means withdraw to player. */
    CompletableFuture<Long> move(UUID token,UUID clan,UUID player,long delta){
        if(delta==0||delta>LIMIT||delta< -LIMIT)return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid amount"));
        AtomicLong result=new AtomicLong();
        return db.execute(c->{
            c.setAutoCommit(false);
            try{
                boolean exists=false;
                try(PreparedStatement p=c.prepareStatement("SELECT clan_id,player_uuid,delta FROM nx_clan_vault_log WHERE token=?")){
                    p.setString(1,token.toString());try(ResultSet r=p.executeQuery()){if(r.next()){
                        if(!r.getString(1).equals(clan.toString())||!r.getString(2).equals(player.toString())||r.getLong(3)!=delta)throw new IllegalStateException("Mismatched token");
                        exists=true;
                    }}
                }
                if(!exists){
                    try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_clan_vault(clan_id,balance) VALUES(?,0)")){p.setString(1,clan.toString());p.executeUpdate();}
                    try(PreparedStatement p=c.prepareStatement("UPDATE nx_clan_vault SET balance=balance+? WHERE clan_id=? AND balance>=? AND balance<=?")){
                        p.setLong(1,delta);p.setString(2,clan.toString());p.setLong(3,Math.max(0,-delta));p.setLong(4,LIMIT-Math.max(0,delta));
                        if(p.executeUpdate()!=1)throw new IllegalStateException("Clan funds or limit");
                    }
                    long change=-delta;
                    try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance>=? AND balance<=?")){
                        p.setLong(1,change);p.setString(2,player.toString());p.setLong(3,Math.max(0,-change));p.setLong(4,Long.MAX_VALUE-Math.max(0,change));
                        if(p.executeUpdate()!=1)throw new IllegalStateException("Player funds or profile");
                    }
                    try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES(?,?,?,?)")){
                        p.setString(1,player.toString());p.setLong(2,change);p.setString(3,change>0?"DEPOSIT":"WITHDRAW");p.setString(4,"CLAN_VAULT:"+token);p.executeUpdate();
                    }
                    try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_clan_vault_log(token,clan_id,player_uuid,delta) VALUES(?,?,?,?)")){
                        p.setString(1,token.toString());p.setString(2,clan.toString());p.setString(3,player.toString());p.setLong(4,delta);p.executeUpdate();
                    }
                }
                result.set(read(c,clan));c.commit();
            }catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
        }).thenApply(v->result.get());
    }
}
