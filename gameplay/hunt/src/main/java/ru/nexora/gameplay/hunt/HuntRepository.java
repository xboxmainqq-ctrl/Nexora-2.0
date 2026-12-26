package ru.nexora.gameplay.hunt;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.hunt.HuntCatalog.*;

final class HuntRepository {
    private final DatabaseService db;private final Clock clock;
    record Kill(UUID player,Species species,boolean elite,Instant at){}
    record Active(String token,Contract contract,String day,long started,long deadline,int kills){
        boolean expired(Instant now){return now.getEpochSecond()>=deadline||!day.equals(dayOf(now));}
    }
    record Progress(int kills,Set<Integer> claims){}
    record Profile(int xp,long kills,long elites,long contracts,int dailyClaims,int dailyKillXp,Set<String> claimedContracts,Active active,Map<Species,Progress> bestiary){}
    enum Result { OK, UNKNOWN, ACTIVE, NO_ACTIVE, STALE, EXPIRED, LOCKED, LIMIT, ALREADY, NOT_READY }

    HuntRepository(DatabaseService db){this(db,Clock.systemUTC());}
    HuntRepository(DatabaseService db,Clock clock){this.db=Objects.requireNonNull(db);this.clock=Objects.requireNonNull(clock);}
    static String dayOf(Instant at){return at.atZone(ZoneOffset.UTC).toLocalDate().toString();}
    Instant now(){return clock.instant();}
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
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_profile (uuid TEXT PRIMARY KEY, xp INTEGER NOT NULL DEFAULT 0, kills INTEGER NOT NULL DEFAULT 0, elites INTEGER NOT NULL DEFAULT 0, contracts INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_daily (uuid TEXT NOT NULL, day TEXT NOT NULL, claims INTEGER NOT NULL DEFAULT 0, kill_xp INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,day))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_active (uuid TEXT PRIMARY KEY, token TEXT NOT NULL, contract TEXT NOT NULL, day TEXT NOT NULL, started INTEGER NOT NULL, deadline INTEGER NOT NULL, kills INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_contract_claims (uuid TEXT NOT NULL, day TEXT NOT NULL, contract TEXT NOT NULL, PRIMARY KEY(uuid,day,contract))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_bestiary (uuid TEXT NOT NULL, species TEXT NOT NULL, kills INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,species))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_hunt_bestiary_claims (uuid TEXT NOT NULL, species TEXT NOT NULL, target INTEGER NOT NULL, PRIMARY KEY(uuid,species,target))");
        }return null;
    });}
    CompletableFuture<Void> prune(String day){return tx(c->{
        for(String table:List.of("nx_hunt_daily","nx_hunt_contract_claims","nx_hunt_active")){
            try(PreparedStatement p=c.prepareStatement("DELETE FROM "+table+" WHERE day<>?")){p.setString(1,day);p.executeUpdate();}
        }return null;
    });}
    private void ensureProfile(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_hunt_profile(uuid) VALUES (?)")){p.setString(1,id.toString());p.executeUpdate();}
    }
    private void ensureDay(Connection c,UUID id,String day)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_hunt_daily(uuid,day) VALUES (?,?)")){p.setString(1,id.toString());p.setString(2,day);p.executeUpdate();}
    }
    private Active active(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT token,contract,day,started,deadline,kills FROM nx_hunt_active WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){
                if(!r.next())return null;
                Contract q=contract(r.getString(2));
                return q==null?null:new Active(r.getString(1),q,r.getString(3),r.getLong(4),r.getLong(5),r.getInt(6));
            }
        }
    }
    CompletableFuture<Profile> read(UUID id){return tx(c->read(c,id,dayOf(now())));}
    private Profile read(Connection c,UUID id,String day)throws SQLException{
        int xp=0,killXp=0,claims=0;long kills=0,elites=0,contracts=0;
        try(PreparedStatement p=c.prepareStatement("SELECT xp,kills,elites,contracts FROM nx_hunt_profile WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){
                if(r.next()){xp=r.getInt(1);kills=r.getLong(2);elites=r.getLong(3);contracts=r.getLong(4);}
            }
        }
        try(PreparedStatement p=c.prepareStatement("SELECT claims,kill_xp FROM nx_hunt_daily WHERE uuid=? AND day=?")){
            p.setString(1,id.toString());p.setString(2,day);try(ResultSet r=p.executeQuery()){
                if(r.next()){claims=r.getInt(1);killXp=r.getInt(2);}
            }
        }
        Set<String> claimed=new HashSet<>();
        try(PreparedStatement p=c.prepareStatement("SELECT contract FROM nx_hunt_contract_claims WHERE uuid=? AND day=?")){
            p.setString(1,id.toString());p.setString(2,day);try(ResultSet r=p.executeQuery()){while(r.next())claimed.add(r.getString(1));}
        }
        Map<Species,Integer> bestiaryKills=new EnumMap<>(Species.class);
        Map<Species,Set<Integer>> bestiaryClaimed=new EnumMap<>(Species.class);
        try(PreparedStatement p=c.prepareStatement("SELECT species,kills FROM nx_hunt_bestiary WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){
                while(r.next()){Species s=Species.parse(r.getString(1));if(s!=null)bestiaryKills.put(s,r.getInt(2));}
            }
        }
        try(PreparedStatement p=c.prepareStatement("SELECT species,target FROM nx_hunt_bestiary_claims WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){
                while(r.next()){Species s=Species.parse(r.getString(1));if(s!=null)bestiaryClaimed.computeIfAbsent(s,k->new HashSet<>()).add(r.getInt(2));}
            }
        }
        Map<Species,Progress> bestiary=new EnumMap<>(Species.class);
        for(Species s:Species.values())bestiary.put(s,new Progress(bestiaryKills.getOrDefault(s,0),Set.copyOf(bestiaryClaimed.getOrDefault(s,Set.of()))));
        return new Profile(xp,kills,elites,contracts,claims,killXp,Set.copyOf(claimed),active(c,id),Map.copyOf(bestiary));
    }

    CompletableFuture<Void> record(List<Kill> batch){
        if(batch.isEmpty())return CompletableFuture.completedFuture(null);
        return tx(c->{for(Kill k:batch)record(c,k);return null;});
    }
    private void record(Connection c,Kill kill)throws SQLException{
        String day=dayOf(kill.at);UUID id=kill.player;
        ensureProfile(c,id);ensureDay(c,id,day);
        int current;
        try(PreparedStatement p=c.prepareStatement("SELECT kill_xp FROM nx_hunt_daily WHERE uuid=? AND day=?")){
            p.setString(1,id.toString());p.setString(2,day);try(ResultSet r=p.executeQuery()){r.next();current=r.getInt(1);}
        }
        int award=Math.clamp(DAILY_KILL_XP_LIMIT-current,0,kill.elite?12:3);
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_hunt_daily SET kill_xp=kill_xp+? WHERE uuid=? AND day=?")){
            p.setInt(1,award);p.setString(2,id.toString());p.setString(3,day);p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_hunt_profile SET xp=MIN(?,xp+?),kills=MIN(1000000000,kills+1),elites=MIN(1000000000,elites+?) WHERE uuid=?")){
            p.setInt(1,MAX_XP);p.setInt(2,award);p.setInt(3,kill.elite?1:0);p.setString(4,id.toString());p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_hunt_bestiary(uuid,species,kills) VALUES (?,?,1) ON CONFLICT(uuid,species) DO UPDATE SET kills=MIN(1000000,kills+1)")){
            p.setString(1,id.toString());p.setString(2,kill.species.name());p.executeUpdate();
        }
        Active a=active(c,id);
        if(a!=null&&!a.expired(kill.at)&&kill.at.toEpochMilli()>=a.started&&a.contract.matches(kill.species,kill.elite)&&a.kills<a.contract.goal()){
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_hunt_active SET kills=kills+1 WHERE uuid=? AND token=?")){
                p.setString(1,id.toString());p.setString(2,a.token);p.executeUpdate();
            }
        }
    }
    CompletableFuture<Result> accept(UUID id,Contract contract){
        return tx(c->{
            if(contract==null)return Result.UNKNOWN;
            Instant at=now();String day=dayOf(at);Profile p=read(c,id,day);
            if(p.active!=null&&!p.active.expired(at))return Result.ACTIVE;
            if(p.xp<contract.unlockXp())return Result.LOCKED;
            if(p.dailyClaims>=DAILY_CONTRACT_LIMIT)return Result.LIMIT;
            if(p.claimedContracts.contains(contract.id()))return Result.ALREADY;
            long midnight=LocalDate.parse(day).plusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
            long deadline=Math.min(midnight,at.plus(Duration.ofMinutes(contract.minutes())).getEpochSecond());
            try(PreparedStatement s=c.prepareStatement("INSERT INTO nx_hunt_active(uuid,token,contract,day,started,deadline,kills) VALUES (?,?,?,?,?,?,0) ON CONFLICT(uuid) DO UPDATE SET token=excluded.token,contract=excluded.contract,day=excluded.day,started=excluded.started,deadline=excluded.deadline,kills=0")){
                s.setString(1,id.toString());s.setString(2,UUID.randomUUID().toString());s.setString(3,contract.id());s.setString(4,day);s.setLong(5,at.toEpochMilli());s.setLong(6,deadline);s.executeUpdate();
            }return Result.OK;
        });
    }
    CompletableFuture<Result> abandon(UUID id,String expectedToken){return tx(c->{
        Active a=active(c,id);if(a==null)return Result.NO_ACTIVE;
        if(expectedToken!=null&&!expectedToken.equals(a.token))return Result.STALE;
        try(PreparedStatement s=c.prepareStatement("DELETE FROM nx_hunt_active WHERE uuid=? AND token=?")){s.setString(1,id.toString());s.setString(2,a.token);s.executeUpdate();}
        return Result.OK;
    });}
    CompletableFuture<Result> claim(UUID id,String expectedToken){return tx(c->{
        Instant at=now();String day=dayOf(at);Profile p=read(c,id,day);Active a=p.active;
        if(a==null)return Result.NO_ACTIVE;
        if(expectedToken!=null&&!expectedToken.equals(a.token))return Result.STALE;
        if(a.expired(at))return Result.EXPIRED;
        if(a.kills<a.contract.goal())return Result.NOT_READY;
        if(p.dailyClaims>=DAILY_CONTRACT_LIMIT)return Result.LIMIT;
        try(PreparedStatement s=c.prepareStatement("INSERT OR IGNORE INTO nx_hunt_contract_claims(uuid,day,contract) VALUES (?,?,?)")){
            s.setString(1,id.toString());s.setString(2,day);s.setString(3,a.contract.id());if(s.executeUpdate()!=1)return Result.ALREADY;
        }
        ensureDay(c,id,day);
        try(PreparedStatement s=c.prepareStatement("UPDATE nx_hunt_daily SET claims=claims+1 WHERE uuid=? AND day=? AND claims<?")){
            s.setString(1,id.toString());s.setString(2,day);s.setInt(3,DAILY_CONTRACT_LIMIT);if(s.executeUpdate()!=1)throw new SQLException("Daily limit");
        }
        reward(c,id,a.contract.money(),a.contract.coins(),a.contract.keys(),a.contract.experience(),"HUNT:"+day+":"+a.contract.id());
        try(PreparedStatement s=c.prepareStatement("UPDATE nx_hunt_profile SET contracts=MIN(1000000000,contracts+1) WHERE uuid=?")){
            s.setString(1,id.toString());s.executeUpdate();
        }
        try(PreparedStatement s=c.prepareStatement("DELETE FROM nx_hunt_active WHERE uuid=? AND token=?")){
            s.setString(1,id.toString());s.setString(2,a.token);s.executeUpdate();
        }return Result.OK;
    });}
    CompletableFuture<Result> milestone(UUID id,Species species,int index){return tx(c->{
        if(species==null||index<0||index>=MILESTONES.size())return Result.UNKNOWN;
        Milestone m=MILESTONES.get(index);int kills=0;
        try(PreparedStatement s=c.prepareStatement("SELECT kills FROM nx_hunt_bestiary WHERE uuid=? AND species=?")){
            s.setString(1,id.toString());s.setString(2,species.name());try(ResultSet r=s.executeQuery()){if(r.next())kills=r.getInt(1);}
        }
        if(kills<m.target())return Result.NOT_READY;
        try(PreparedStatement s=c.prepareStatement("INSERT OR IGNORE INTO nx_hunt_bestiary_claims(uuid,species,target) VALUES (?,?,?)")){
            s.setString(1,id.toString());s.setString(2,species.name());s.setInt(3,m.target());if(s.executeUpdate()!=1)return Result.ALREADY;
        }
        reward(c,id,m.money(),m.coins(),m.keys(),m.xp(),"BESTIARY:"+species.name()+":"+m.target());return Result.OK;
    });}
    private void reward(Connection c,UUID id,long money,long coins,long keys,int experience,String description)throws SQLException{
        // Transaction uses Foundation's serialized DB writer, existing balance & ledger.
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
            p.setLong(1,money);p.setString(2,id.toString());p.setLong(3,Long.MAX_VALUE-money);if(p.executeUpdate()!=1)throw new SQLException("Player profile absent or balance full");
        }
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
            p.setString(1,id.toString());p.setLong(2,money);p.setString(3,description);p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gameplay_wallet(uuid) VALUES (?)")){
            p.setString(1,id.toString());p.executeUpdate();
        }
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=coins+?,keys=keys+? WHERE uuid=? AND coins+? BETWEEN 0 AND 1000000000 AND keys+? BETWEEN 0 AND 1000000")){
            p.setLong(1,coins);p.setLong(2,keys);p.setString(3,id.toString());p.setLong(4,coins);p.setLong(5,keys);if(p.executeUpdate()!=1)throw new SQLException("Wallet full");
        }
        ensureProfile(c,id);
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_hunt_profile SET xp=MIN(?,xp+?) WHERE uuid=?")){
            p.setInt(1,MAX_XP);p.setInt(2,experience);p.setString(3,id.toString());p.executeUpdate();
        }
    }
}
