package ru.nexora.gameplay.donorgear;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.time.Clock;
import java.util.concurrent.*;

final class GearRepository {
    enum State{READY,DELIVERING,DELIVERED,REFUNDED}
    enum Result{OK,NOT_FOUND,STALE,OWNER,BALANCE,LIMIT,PROFILE,WAIT}
    record Order(UUID id,UUID owner,String sku,long cost,State state,String marker,long created,long updated){}
    record Outcome(Result result,Order order){}
    record Page(List<Order> orders,boolean next,int index){}
    record Activation(Result result,long waitSeconds,String token){}
    record ConsumeReview(UUID serial,UUID holder,String token,long reserved){}
    private final DatabaseService db;private final Clock clock;
    GearRepository(DatabaseService db){this(db,Clock.systemUTC());}
    GearRepository(DatabaseService db,Clock clock){this.db=Objects.requireNonNull(db);this.clock=Objects.requireNonNull(clock);}
    long now(){return clock.millis();}
    static final int PAGE=21;
    private static final String COLUMNS="id,owner,sku,cost,state,marker,created,updated";
    @FunctionalInterface interface Work<T>{T run(Connection c)throws Exception;}
    static final class Refusal extends RuntimeException {private static final long serialVersionUID=1L;final Result result;Refusal(Result r){super(r.name());result=r;}}
    private static void refuse(Result r){throw new Refusal(r);}
    private <T> CompletableFuture<T> tx(Work<T> work){
        CompletableFuture<T> out=new CompletableFuture<>();
        db.execute(c->{
            c.setAutoCommit(false);
            T value;
            try{value=work.run(c);c.commit();}catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
            out.complete(value);
        }).exceptionally(e->{out.completeExceptionally(e);return null;});
        return out;
    }
    private CompletableFuture<Outcome> action(Work<Outcome> work){
        return tx(work).exceptionally(e->{
            for(Throwable t=e;t!=null;t=t.getCause())if(t instanceof Refusal f)return new Outcome(f.result,null);
            throw new CompletionException(e);
        });
    }
    CompletableFuture<Void> initialize(){return tx(c->{
        try(Statement s=c.createStatement()){
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS nx_gear_orders(
                  id TEXT PRIMARY KEY,
                  owner TEXT NOT NULL,
                  sku TEXT NOT NULL,
                  cost INTEGER NOT NULL CHECK(cost BETWEEN 1 AND 10000),
                  state TEXT NOT NULL CHECK(state IN ('READY','DELIVERING','DELIVERED','REFUNDED')),
                  marker TEXT NOT NULL DEFAULT '',
                  created INTEGER NOT NULL,updated INTEGER NOT NULL,
                  FOREIGN KEY(owner) REFERENCES nx_players(uuid))
                """);
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_gear_owner_state ON nx_gear_orders(owner,state,created)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_gear_review ON nx_gear_orders(state,created)");
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS nx_gear_cooldowns(
                  scope TEXT PRIMARY KEY, until_ms INTEGER NOT NULL, token TEXT NOT NULL)
                """);
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_gear_cd_expiry ON nx_gear_cooldowns(until_ms)");
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS nx_gear_consumed(
                    serial TEXT PRIMARY KEY, holder TEXT NOT NULL, token TEXT NOT NULL, reserved INTEGER NOT NULL,
                    state TEXT NOT NULL DEFAULT 'RESERVED' CHECK(state IN ('RESERVED','CONSUMED')),
                    FOREIGN KEY(serial) REFERENCES nx_gear_orders(id))
                """);
        }return null;
    });}
    private boolean profile(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM nx_players WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){return r.next();}
        }
    }
    private long coins(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT coins FROM nx_gameplay_wallet WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){return r.next()?r.getLong(1):0L;}
        }
    }
    CompletableFuture<Long> coins(UUID id){return tx(c->coins(c,id));}
    CompletableFuture<Boolean> hasOrders(){return tx(c->{try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT 1 FROM nx_gear_orders LIMIT 1")){return r.next();}});}
    private static Order read(ResultSet r)throws SQLException{
        return new Order(UUID.fromString(r.getString("id")),UUID.fromString(r.getString("owner")),r.getString("sku"),r.getLong("cost"),
          State.valueOf(r.getString("state")),r.getString("marker"),r.getLong("created"),r.getLong("updated"));
    }
    private Order order(Connection c,UUID order)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT "+COLUMNS+" FROM nx_gear_orders WHERE id=?")){
            p.setString(1,order.toString());try(ResultSet r=p.executeQuery()){return r.next()?read(r):null;}
        }
    }
    CompletableFuture<Order> lookup(UUID serial){return tx(c->order(c,serial));}
    private Order require(Connection c,UUID order,UUID owner)throws SQLException{
        Order row=order(c,order);if(row==null)refuse(Result.NOT_FOUND);
        if(!row.owner().equals(owner))refuse(Result.OWNER);
        return row;
    }
    private void delta(Connection c,UUID id,long amount)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_gameplay_wallet SET coins=coins+? WHERE uuid=? AND coins+? BETWEEN 0 AND 1000000000")){
            p.setLong(1,amount);p.setString(2,id.toString());p.setLong(3,amount);if(p.executeUpdate()!=1)refuse(Result.BALANCE);
        }
    }
    CompletableFuture<Outcome> buy(UUID id,String sku,UUID serial){
        GearCatalog.Product product=GearCatalog.product(sku);
        if(product==null||serial==null)return CompletableFuture.completedFuture(new Outcome(Result.NOT_FOUND,null));
        return action(c->{
            Order previous=order(c,serial);
            if(previous!=null){
                if(!previous.owner().equals(id)||!previous.sku().equals(product.sku()))refuse(Result.STALE);
                return new Outcome(Result.OK,previous); // idempotency, never re-charge
            }
            if(!profile(c,id))refuse(Result.PROFILE);
            try(PreparedStatement p=c.prepareStatement("SELECT COUNT(*) FROM nx_gear_orders WHERE owner=? AND state IN ('READY','DELIVERING')")){
                p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){if(r.next()&&r.getInt(1)>=30)refuse(Result.LIMIT);}
            }
            delta(c,id,-product.cost());
            long now=now();
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_gear_orders(id,owner,sku,cost,state,created,updated) VALUES (?,?,?,?,'READY',?,?)")){
                p.setString(1,serial.toString());p.setString(2,id.toString());p.setString(3,product.sku());p.setLong(4,product.cost());p.setLong(5,now);p.setLong(6,now);p.executeUpdate();
            }
            return new Outcome(Result.OK,order(c,serial));
        });
    }
    CompletableFuture<Outcome> beginClaim(UUID who,UUID serial){
        return action(c->{
            Order row=require(c,serial,who);if(row.state()!=State.READY)refuse(Result.STALE);
            String marker=UUID.randomUUID().toString();
            transition(c,row,State.DELIVERING,marker);
            return new Outcome(Result.OK,order(c,serial));
        });
    }
    private void transition(Connection c,Order row,State next,String marker)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_gear_orders SET state=?, marker=?, updated=? WHERE id=? AND state=? AND marker=?")){
            p.setString(1,next.name());p.setString(2,marker);p.setLong(3,now());p.setString(4,row.id().toString());p.setString(5,row.state().name());p.setString(6,row.marker());
            if(p.executeUpdate()!=1)refuse(Result.STALE);
        }
    }
    private CompletableFuture<Outcome> finish(UUID who,UUID serial,String marker,State next){
        return action(c->{
            Order row=require(c,serial,who);if(row.state()!=State.DELIVERING||marker==null||!marker.equals(row.marker()))refuse(Result.STALE);
            transition(c,row,next,next==State.READY?"":marker);
            return new Outcome(Result.OK,order(c,serial));
        });
    }
    CompletableFuture<Outcome> release(UUID who,UUID serial,String marker){return finish(who,serial,marker,State.READY);}
    CompletableFuture<Outcome> complete(UUID who,UUID serial,String marker){return finish(who,serial,marker,State.DELIVERED);}
    CompletableFuture<Outcome> refund(UUID who,UUID serial){
        return action(c->{
            Order row=require(c,serial,who);if(row.state()!=State.READY)refuse(Result.STALE);
            delta(c,who,row.cost());transition(c,row,State.REFUNDED,"");
            return new Outcome(Result.OK,order(c,serial));
        });
    }
    CompletableFuture<Page> page(UUID owner,boolean reviewOnly,int page){
        page=Math.clamp(page,0,1000);final int index=page;
        return tx(c->{
            String where=reviewOnly?"state='DELIVERING'":"owner=?";
            List<Order> rows=new ArrayList<>();
            try(PreparedStatement p=c.prepareStatement("SELECT "+COLUMNS+" FROM nx_gear_orders WHERE "+where+" ORDER BY CASE state WHEN 'READY' THEN 0 WHEN 'DELIVERING' THEN 1 ELSE 2 END, created DESC,id DESC LIMIT ? OFFSET ?")){
                int n=1;if(!reviewOnly)p.setString(n++,owner.toString());
                p.setInt(n++,PAGE+1);p.setInt(n,index*PAGE);
                try(ResultSet r=p.executeQuery()){while(r.next())rows.add(read(r));}
            }
            boolean next=rows.size()>PAGE;if(next)rows.remove(rows.size()-1);
            return new Page(List.copyOf(rows),next,index);
        });
    }
    /** One persistent timer per player (all talismans/heads) and per transferable signed item. */
    CompletableFuture<Activation> activate(UUID holder,UUID serial,String sku){
        GearCatalog.Product product=GearCatalog.product(sku);
        if(product==null||(product.category()!=GearCatalog.Category.TALISMAN&&product.category()!=GearCatalog.Category.HEAD)||serial==null)
            return CompletableFuture.completedFuture(new Activation(Result.NOT_FOUND,0,""));
        return reserveCooldown(holder,serial,product,product.cooldown(),"");
    }
    /** Separate shared cooldown for combat runes. Transfer and relog cannot reset either scope. */
    CompletableFuture<Activation> triggerRune(UUID holder,UUID serial,String sku){
        GearCatalog.Product product=GearCatalog.product(sku);
        if(product==null||product.rune()==null||serial==null)return CompletableFuture.completedFuture(new Activation(Result.NOT_FOUND,0,""));
        return reserveCooldown(holder,serial,product,product.rune().cooldown(),"R:");
    }
    private CompletableFuture<Activation> reserveCooldown(UUID holder,UUID serial,GearCatalog.Product product,int seconds,String prefix){
        return tx(c->{
            if(!profile(c,holder))return new Activation(Result.PROFILE,0,"");
            Order o=order(c,serial);
            if(o==null||!o.sku().equals(product.sku())||o.state()!=State.DELIVERED)return new Activation(Result.STALE,0,"");
            long now=now(),latest=0;
            try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_gear_cooldowns WHERE until_ms<=?")){p.setLong(1,now);p.executeUpdate();}
            String[] scopes={prefix+"P:"+holder,prefix+"I:"+serial};
            try(PreparedStatement p=c.prepareStatement("SELECT until_ms FROM nx_gear_cooldowns WHERE scope=?")){
                for(String scope:scopes){p.setString(1,scope);try(ResultSet r=p.executeQuery()){if(r.next())latest=Math.max(latest,r.getLong(1));}}
            }
            if(latest>now)return new Activation(Result.WAIT,(latest-now+999)/1000,"");
            String marker=UUID.randomUUID().toString();
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_gear_cooldowns(scope,until_ms,token) VALUES (?,?,?)")){
                for(String scope:scopes){p.setString(1,scope);p.setLong(2,now+seconds*1000L);p.setString(3,marker);p.executeUpdate();}
            }
            return new Activation(Result.OK,0,marker);
        });
    }
    CompletableFuture<Void> releaseActivation(UUID holder,UUID serial,String token){return releaseCooldown(holder,serial,token,"");}
    CompletableFuture<Void> releaseRune(UUID holder,UUID serial,String token){return releaseCooldown(holder,serial,token,"R:");}
    private CompletableFuture<Void> releaseCooldown(UUID holder,UUID serial,String token,String prefix){
        return tx(c->{
            try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_gear_cooldowns WHERE scope=? AND token=?")){
                for(String scope:new String[]{prefix+"P:"+holder,prefix+"I:"+serial}){p.setString(1,scope);p.setString(2,token);p.executeUpdate();}
            }return null;
        });
    }

    /** Exactly one use reservation for a delivered consumable serial. Never release after an inventory write. */
    CompletableFuture<Activation> beginConsume(UUID holder,UUID serial,String sku){
        GearCatalog.Product product=GearCatalog.product(sku);
        if(product==null||product.category()!=GearCatalog.Category.POTION||serial==null)return CompletableFuture.completedFuture(new Activation(Result.NOT_FOUND,0,""));
        return tx(c->{
            if(!profile(c,holder))return new Activation(Result.PROFILE,0,"");
            Order o=order(c,serial);
            if(o==null||!o.sku().equals(product.sku())||o.state()!=State.DELIVERED)return new Activation(Result.STALE,0,"");
            String marker=UUID.randomUUID().toString();
            try(PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO nx_gear_consumed(serial,holder,token,reserved) VALUES(?,?,?,?)")){
                p.setString(1,serial.toString());p.setString(2,holder.toString());p.setString(3,marker);p.setLong(4,now());
                if(p.executeUpdate()!=1)return new Activation(Result.STALE,0,"");
            }
            return new Activation(Result.OK,0,marker);
        });
    }
    CompletableFuture<Void> releaseConsume(UUID holder,UUID serial,String token){
        return tx(c->{
            try(PreparedStatement p=c.prepareStatement("DELETE FROM nx_gear_consumed WHERE serial=? AND holder=? AND token=? AND state='RESERVED'")){
                p.setString(1,serial.toString());p.setString(2,holder.toString());p.setString(3,token);p.executeUpdate();
            }return null;
        });
    }

    CompletableFuture<Boolean> finishConsume(UUID holder,UUID serial,String token){
        return tx(c->{
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_gear_consumed SET state='CONSUMED' WHERE serial=? AND holder=? AND token=? AND state='RESERVED'")){
                p.setString(1,serial.toString());p.setString(2,holder.toString());p.setString(3,token);return p.executeUpdate()==1;
            }
        });
    }
    CompletableFuture<List<ConsumeReview>> consumeReviews(int page){
        int index=Math.clamp(page,0,1000);
        return tx(c->{
            List<ConsumeReview> rows=new ArrayList<>();
            try(PreparedStatement p=c.prepareStatement("SELECT serial,holder,token,reserved FROM nx_gear_consumed WHERE state='RESERVED' ORDER BY reserved DESC LIMIT 20 OFFSET ?")){
                p.setInt(1,index*20);try(ResultSet r=p.executeQuery()){while(r.next())rows.add(new ConsumeReview(UUID.fromString(r.getString(1)),UUID.fromString(r.getString(2)),r.getString(3),r.getLong(4)));}
            }return List.copyOf(rows);
        });
    }
}
