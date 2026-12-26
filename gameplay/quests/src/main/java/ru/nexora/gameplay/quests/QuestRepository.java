package ru.nexora.gameplay.quests;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.quests.QuestCatalog.*;

final class QuestRepository {
    private static final String STORY_PERIOD = "story";
    private final DatabaseService db;
    record Position(String world,int x,int y,int z) {}
    sealed interface Signal permits Progress, Placement, Break {}
    record Progress(UUID player,Kind kind,String day) implements Signal {}
    record Placement(Position pos) implements Signal {}
    /** A null player means clear the placement marker without providing credit. */
    record Break(Position pos,UUID player,Kind kind,String day) implements Signal {}
    record Status(Quest quest,int progress,boolean claimed,boolean available) {}
    enum Claim { ACCEPTED, NOT_READY, ALREADY_CLAIMED, EXPIRED, LOCKED }

    QuestRepository(DatabaseService db) { this.db=Objects.requireNonNull(db); }
    static String today() { return LocalDate.now(ZoneOffset.UTC).toString(); }

    @FunctionalInterface interface Work<T> { T run(Connection c)throws Exception; }
    private <T> CompletableFuture<T> transaction(Work<T> work) {
        CompletableFuture<T> result=new CompletableFuture<>();
        db.execute(c->{
            c.setAutoCommit(false);
            T value;
            try { value=work.run(c); c.commit(); }
            catch(Exception e) { c.rollback(); throw e; }
            finally { c.setAutoCommit(true); }
            result.complete(value);
        }).exceptionally(e->{result.completeExceptionally(e);return null;});
        return result;
    }
    CompletableFuture<Void> initialize() {
        return transaction(c->{
            try(Statement s=c.createStatement()) {
                s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_quests_progress (uuid TEXT NOT NULL, period TEXT NOT NULL, kind TEXT NOT NULL, amount INTEGER NOT NULL CHECK(amount>=0), PRIMARY KEY(uuid,period,kind))");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_quests_claims (uuid TEXT NOT NULL, period TEXT NOT NULL, quest TEXT NOT NULL, PRIMARY KEY(uuid,period,quest))");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_quests_placed (world TEXT NOT NULL,x INTEGER NOT NULL,y INTEGER NOT NULL,z INTEGER NOT NULL,PRIMARY KEY(world,x,y,z))");
                s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_quests_mined (day TEXT NOT NULL,world TEXT NOT NULL,x INTEGER NOT NULL,y INTEGER NOT NULL,z INTEGER NOT NULL,PRIMARY KEY(day,world,x,y,z))");
            }
            return null;
        });
    }
    CompletableFuture<Void> prune(String day) {
        return transaction(c->{
            for(String table:List.of("nx_quests_progress","nx_quests_claims")) {
                try(PreparedStatement p=c.prepareStatement("DELETE FROM "+table+" WHERE period<>? AND period<>?")) {
                    p.setString(1, STORY_PERIOD);p.setString(2,day);p.executeUpdate();
                }
            }
            try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_quests_mined WHERE day<>?")) {
                p.setString(1,day);p.executeUpdate();
            }
            return null;
        });
    }

    CompletableFuture<Void> apply(List<Signal> signals) {
        if(signals.isEmpty())return CompletableFuture.completedFuture(null);
        return transaction(c->{
            // Preserve event order across an entire batch: place then break never gives credit.
            for(Signal signal:signals) {
                switch(signal) {
                    case Progress p -> progress(c,p.player,p.kind,p.day);
                    case Placement p -> placed(c,p.pos);
                    case Break b -> {
                        boolean wasPlaced=removePlacement(c,b.pos);
                        if(!wasPlaced&&b.player!=null&&firstBreak(c,b.pos,b.day))progress(c,b.player,b.kind,b.day);
                    }
                }
            }
            return null;
        });
    }
    private void placed(Connection c,Position pos)throws SQLException {
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_quests_placed(world,x,y,z) VALUES (?,?,?,?)")) {
            bindPos(p,1,pos);p.executeUpdate();
        }
    }
    private boolean removePlacement(Connection c,Position pos)throws SQLException {
        try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_quests_placed WHERE world=? AND x=? AND y=? AND z=?")) {
            bindPos(p,1,pos);return p.executeUpdate()!=0;
        }
    }
    private boolean firstBreak(Connection c,Position pos,String day)throws SQLException {
        try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_quests_mined(day,world,x,y,z) VALUES (?,?,?,?,?)")) {
            p.setString(1,day);bindPos(p,2,pos);return p.executeUpdate()!=0;
        }
    }
    private static void bindPos(PreparedStatement p,int i,Position pos)throws SQLException {
        p.setString(i,pos.world);p.setInt(i+1,pos.x);p.setInt(i+2,pos.y);p.setInt(i+3,pos.z);
    }
    private void progress(Connection c,UUID uuid,Kind kind,String day)throws SQLException {
        for(Track track:Track.values()) {
            int cap=cap(track,kind);
            if(cap<=0)continue;
            String period=track==Track.STORY?STORY_PERIOD:day;
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_quests_progress(uuid,period,kind,amount) VALUES (?,?,?,1) ON CONFLICT(uuid,period,kind) DO UPDATE SET amount=MIN(?,amount+1) WHERE amount<?")) {
                p.setString(1,uuid.toString());p.setString(2,period);p.setString(3,kind.name());p.setInt(4,cap);p.setInt(5,cap);p.executeUpdate();
            }
        }
    }

    CompletableFuture<List<Status>> read(UUID player,Track track,String day) {
        return transaction(c->read(c,player,track,day));
    }
    private List<Status> read(Connection c,UUID uuid,Track track,String day)throws SQLException {
        String period=track==Track.STORY?STORY_PERIOD:day;
        Map<Kind,Integer> counters=new EnumMap<>(Kind.class);
        Set<String> claimed=new HashSet<>();
        try(PreparedStatement p=c.prepareStatement("SELECT kind,amount FROM nx_quests_progress WHERE uuid=? AND period=?")) {
            p.setString(1,uuid.toString());p.setString(2,period);
            try(ResultSet r=p.executeQuery()){while(r.next())counters.put(Kind.valueOf(r.getString(1)),r.getInt(2));}
        }
        try(PreparedStatement p=c.prepareStatement("SELECT quest FROM nx_quests_claims WHERE uuid=? AND period=?")) {
            p.setString(1,uuid.toString());p.setString(2,period);
            try(ResultSet r=p.executeQuery()){while(r.next())claimed.add(r.getString(1));}
        }
        List<Status> result=new ArrayList<>();boolean unlocked=true;
        List<Quest> quests=track==Track.STORY?STORY:DAILY;
        for(Quest q:quests) {
            boolean got=claimed.contains(q.id());
            int count=q.kind()==Kind.ALL?(int)DAILY.stream().filter(a->a.kind()!=Kind.ALL&&claimed.contains(a.id())).count():counters.getOrDefault(q.kind(),0);
            result.add(new Status(q,Math.min(q.goal(),count),got,unlocked));
            if(track==Track.STORY&&!got)unlocked=false;
        }
        return List.copyOf(result);
    }
    CompletableFuture<Claim> claim(UUID player,Quest quest,String expectedDay) {
        return transaction(c->{
            // Stale menu clicks never claim a replacement quest for the new day.
            if(quest.track()==Track.DAILY&&!today().equals(expectedDay))return Claim.EXPIRED;
            Status status=read(c,player,quest.track(),expectedDay).stream().filter(s->s.quest().id().equals(quest.id())).findFirst().orElseThrow();
            if(status.claimed())return Claim.ALREADY_CLAIMED;
            if(!status.available())return Claim.LOCKED;
            if(status.progress()<quest.goal())return Claim.NOT_READY;
            String period=quest.track()==Track.STORY?STORY_PERIOD:expectedDay;
            try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_quests_claims(uuid,period,quest) VALUES (?,?,?)")){
                p.setString(1,player.toString());p.setString(2,period);p.setString(3,quest.id());
                if(p.executeUpdate()!=1)return Claim.ALREADY_CLAIMED;
            }
            // The claim marker and BOTH existing wallets commit on the same connection.
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
                p.setLong(1,quest.money());p.setString(2,player.toString());p.setLong(3,Long.MAX_VALUE-quest.money());
                if(p.executeUpdate()!=1)throw new SQLException("Player profile absent or balance limit exceeded");
            }
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
                p.setString(1,player.toString());p.setLong(2,quest.money());p.setString(3,"QUEST:"+period+":"+quest.id());p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gameplay_wallet(uuid) VALUES (?)")){
                p.setString(1,player.toString());p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=coins+?,keys=keys+? WHERE uuid=? AND coins+? BETWEEN 0 AND 1000000000 AND keys+? BETWEEN 0 AND 1000000")){
                p.setLong(1,quest.coins());p.setLong(2,quest.keys());p.setString(3,player.toString());p.setLong(4,quest.coins());p.setLong(5,quest.keys());
                if(p.executeUpdate()!=1)throw new SQLException("NXCoins or key limit exceeded");
            }
            return Claim.ACCEPTED;
        });
    }
}
