package ru.nexora.gameplay.auction;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** All currency operations, ownership transitions and listings share the core single-writer SQL transaction. */
final class AuctionRepository {
    enum Status { PREPARED, ACTIVE, READY, DELIVERING, CLOSED, ABORTED, REFUNDED }
    enum Result { OK, NOT_FOUND, NOT_OWNER, OWN_ITEM, NOT_AVAILABLE, BALANCE, SELLER_BALANCE, LIMIT, PROFILE, STALE }
    enum View { MARKET, MINE, MAIL, REVIEW, HISTORY }
    record Limits(int tax,int hours,int listings,int market,int mailbox,long maxPrice) {
        Limits {
            tax=Math.clamp(tax,0,20); hours=Math.clamp(hours,1,168);
            listings=Math.clamp(listings,1,20); market=Math.clamp(market,20,5000);
            mailbox=Math.clamp(mailbox,10,100); maxPrice=Math.clamp(maxPrice,1L,1000000000L);
        }
    }
    record Lot(long id,String token,UUID seller,String sellerName,UUID buyer,UUID holder,
               String title,int icon,int count,byte[] item,long price,long fee,Status status,long created,long expires,long updated,String marker) {
        long proceeds(){return price-fee;}
        boolean isPurchased(){return buyer!=null;}
    }
    record Page(List<Lot> lots,boolean next,int index){}
    record Outcome(Result result,Lot lot){}
    static final int PAGE_SIZE=28;
    private static final String COLUMNS="id,token,seller,seller_name,buyer,holder,title,icon,count,item,price,fee,state,created,expires,updated,marker";
    private final DatabaseService db; private final Clock clock; private final Limits limits;
    AuctionRepository(DatabaseService db,Limits limits){this(db,limits,Clock.systemUTC());}
    AuctionRepository(DatabaseService db,Limits limits,Clock clock){this.db=Objects.requireNonNull(db);this.limits=Objects.requireNonNull(limits);this.clock=Objects.requireNonNull(clock);}
    long now(){return clock.instant().getEpochSecond();}
    long fee(long price){return Math.min(price-1,(price*limits.tax()+99)/100);}
    @FunctionalInterface interface Work<T>{T run(Connection c)throws Exception;}
    static final class Refusal extends RuntimeException {private static final long serialVersionUID=1L;final Result result; Refusal(Result r){super(r.name());result=r;}}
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
    private CompletableFuture<Outcome> action(Work<Outcome> work){
        return tx(work).exceptionally(e->{
            for(Throwable t=e;t!=null;t=t.getCause())if(t instanceof Refusal f)return new Outcome(f.result,null);
            throw new CompletionException(e);
        });
    }
    private static void refuse(Result r){throw new Refusal(r);}
    CompletableFuture<Void> initialize(){return tx(c->{
        try(Statement s=c.createStatement()){
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS nx_auction_lots(
                    id INTEGER PRIMARY KEY AUTOINCREMENT, token TEXT NOT NULL UNIQUE,
                    seller TEXT NOT NULL, seller_name TEXT NOT NULL, buyer TEXT, holder TEXT NOT NULL,
                    title TEXT NOT NULL, icon INTEGER NOT NULL, count INTEGER NOT NULL CHECK(count BETWEEN 1 AND 64),
                    item BLOB NOT NULL CHECK(length(item) BETWEEN 1 AND 32768),
                    price INTEGER NOT NULL CHECK(price>0), fee INTEGER NOT NULL CHECK(fee>=0 AND fee<price),
                    state TEXT NOT NULL CHECK(state IN ('PREPARED','ACTIVE','READY','DELIVERING','CLOSED','ABORTED','REFUNDED')),
                    created INTEGER NOT NULL, expires INTEGER NOT NULL, updated INTEGER NOT NULL, marker TEXT NOT NULL DEFAULT '',
                    FOREIGN KEY(seller) REFERENCES nx_players(uuid))
                """);
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_ah_market ON nx_auction_lots(state,id DESC)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_ah_seller ON nx_auction_lots(seller,state)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS nx_ah_holder ON nx_auction_lots(holder,state)");
        }return null;
    });}
    private static Lot lot(ResultSet r)throws SQLException{
        String buyer=r.getString("buyer");
        return new Lot(r.getLong("id"),r.getString("token"),UUID.fromString(r.getString("seller")),r.getString("seller_name"),
            buyer==null?null:UUID.fromString(buyer),UUID.fromString(r.getString("holder")),
            r.getString("title"),r.getInt("icon"),r.getInt("count"),r.getBytes("item"),r.getLong("price"),r.getLong("fee"),
            Status.valueOf(r.getString("state")),r.getLong("created"),r.getLong("expires"),r.getLong("updated"),r.getString("marker"));
    }
    private Lot get(Connection c,long id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT "+COLUMNS+" FROM nx_auction_lots WHERE id=?")){
            p.setLong(1,id);try(ResultSet r=p.executeQuery()){return r.next()?lot(r):null;}
        }
    }
    private int count(Connection c,String where,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT COUNT(*) FROM nx_auction_lots WHERE "+where)){
            if(id!=null)p.setString(1,id.toString());
            try(ResultSet r=p.executeQuery()){r.next();return r.getInt(1);}
        }
    }
    private int pending(Connection c,UUID id)throws SQLException{
        return count(c,"holder=? AND state IN ('PREPARED','ACTIVE','READY','DELIVERING')",id);
    }
    private void profile(Connection c,UUID id)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM nx_players WHERE uuid=?")){
            p.setString(1,id.toString());try(ResultSet r=p.executeQuery()){if(!r.next())refuse(Result.PROFILE);}
        }
    }
    private int expire(Connection c)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_auction_lots SET state='READY',updated=? WHERE state='ACTIVE' AND expires<=?")){
            p.setLong(1,now());p.setLong(2,now());return p.executeUpdate();
        }
    }
    CompletableFuture<Integer> expire(){return tx(this::expire);}
    CompletableFuture<Outcome> prepare(UUID seller,String name,String title,int icon,int count,byte[] item,long price){
        if(price<1||price>limits.maxPrice()||count<1||count>64||item==null||item.length<1||item.length>32768)return CompletableFuture.completedFuture(new Outcome(Result.LIMIT,null));
        if(name==null||name.length()>64||title==null||title.length()>120)return CompletableFuture.completedFuture(new Outcome(Result.LIMIT,null));
        String token=UUID.randomUUID().toString();
        return action(c->{
            expire(c);profile(c,seller);
            if(count(c,"seller=? AND state IN ('ACTIVE','PREPARED')",seller)>=limits.listings()
                    ||pending(c,seller)>=limits.mailbox()
                    ||count(c,"state IN ('ACTIVE','PREPARED')",null)>=limits.market())refuse(Result.LIMIT);
            long now=now();
            try(PreparedStatement p=c.prepareStatement("""
                INSERT INTO nx_auction_lots(token,seller,seller_name,holder,title,icon,count,item,price,fee,state,created,expires,updated,marker)
                VALUES (?,?,?,?,?,?,?,?,?,?,'PREPARED',?,?,?,?)
                """)){
                int i=1;p.setString(i++,token);p.setString(i++,seller.toString());p.setString(i++,name);p.setString(i++,seller.toString());
                p.setString(i++,title);p.setInt(i++,icon);p.setInt(i++,count);p.setBytes(i++,item);p.setLong(i++,price);p.setLong(i++,fee(price));
                p.setLong(i++,now);p.setLong(i++,now+limits.hours()*3600L);p.setLong(i++,now);p.setString(i,"SELL:"+token);p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("SELECT "+COLUMNS+" FROM nx_auction_lots WHERE token=?")){
                p.setString(1,token);try(ResultSet r=p.executeQuery()){if(!r.next())throw new SQLException("Inserted lot missing");return new Outcome(Result.OK,lot(r));}
            }
        });
    }
    private Outcome transition(Connection c,long id,UUID holder,Status from,Status to,String marker)throws SQLException{
        Lot l=get(c,id);if(l==null)refuse(Result.NOT_FOUND);if(!l.holder().equals(holder))refuse(Result.NOT_OWNER);
        if(l.status()!=from)refuse(Result.STALE);
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_auction_lots SET state=?, marker=?, updated=? WHERE id=? AND holder=? AND state=?")){
            p.setString(1,to.name());p.setString(2,marker);p.setLong(3,now());p.setLong(4,id);p.setString(5,holder.toString());p.setString(6,from.name());
            if(p.executeUpdate()!=1)refuse(Result.STALE);
        }return new Outcome(Result.OK,get(c,id));
    }
    CompletableFuture<Outcome> activate(long id,UUID seller){return action(c->transition(c,id,seller,Status.PREPARED,Status.ACTIVE,""));}
    CompletableFuture<Outcome> abort(long id,UUID seller){return action(c->transition(c,id,seller,Status.PREPARED,Status.ABORTED,""));}
    CompletableFuture<Outcome> cancel(long id,UUID seller){return action(c->{expire(c);return transition(c,id,seller,Status.ACTIVE,Status.READY,"");});}
    CompletableFuture<Outcome> beginClaim(long id,UUID holder){
        String marker="CLAIM:"+UUID.randomUUID();
        return action(c->{expire(c);return transition(c,id,holder,Status.READY,Status.DELIVERING,marker);});
    }
    private Outcome claimTransition(Connection c,long id,UUID holder,String marker,Status to)throws SQLException{
        Lot l=get(c,id);
        if(l==null)refuse(Result.NOT_FOUND);
        if(!l.holder().equals(holder))refuse(Result.NOT_OWNER);
        if(l.status()!=Status.DELIVERING||marker==null||!marker.equals(l.marker()))refuse(Result.STALE);
        return transition(c,id,holder,Status.DELIVERING,to,"");
    }
    CompletableFuture<Outcome> releaseClaim(long id,UUID holder,String marker){return action(c->claimTransition(c,id,holder,marker,Status.READY));}
    CompletableFuture<Outcome> finishClaim(long id,UUID holder,String marker){return action(c->claimTransition(c,id,holder,marker,Status.CLOSED));}
    CompletableFuture<Outcome> read(long id){return action(c->{expire(c);Lot l=get(c,id);return new Outcome(l==null?Result.NOT_FOUND:Result.OK,l);});}
    private void debit(Connection c,UUID id,long amount,Result error)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance-? WHERE uuid=? AND balance>=?")){
            p.setLong(1,amount);p.setString(2,id.toString());p.setLong(3,amount);if(p.executeUpdate()!=1)refuse(error);
        }
    }
    private void credit(Connection c,UUID id,long amount)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
            p.setLong(1,amount);p.setString(2,id.toString());p.setLong(3,Long.MAX_VALUE-amount);if(p.executeUpdate()!=1)refuse(Result.PROFILE);
        }
    }
    private void ledger(Connection c,UUID id,long amount,String description)throws SQLException{
        try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,?,?)")){
            p.setString(1,id.toString());p.setLong(2,amount);p.setString(3,amount<0?"WITHDRAW":"DEPOSIT");p.setString(4,description);p.executeUpdate();
        }
    }
    CompletableFuture<Outcome> buy(long id,UUID buyer){
        return action(c->{
            expire(c);Lot l=get(c,id);if(l==null)refuse(Result.NOT_FOUND);if(l.status()!=Status.ACTIVE)refuse(Result.NOT_AVAILABLE);
            if(l.seller().equals(buyer))refuse(Result.OWN_ITEM);
            if(pending(c,buyer)>=limits.mailbox())refuse(Result.LIMIT);
            profile(c,buyer);
            debit(c,buyer,l.price(),Result.BALANCE);credit(c,l.seller(),l.proceeds());
            ledger(c,buyer,-l.price(),"AH_BUY:"+l.id());ledger(c,l.seller(),l.proceeds(),"AH_SELL:"+l.id()+":FEE="+l.fee());
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_auction_lots SET state='READY',buyer=?,holder=?,updated=? WHERE id=? AND state='ACTIVE'")){
                p.setString(1,buyer.toString());p.setString(2,buyer.toString());p.setLong(3,now());p.setLong(4,id);if(p.executeUpdate()!=1)refuse(Result.STALE);
            }return new Outcome(Result.OK,get(c,id));
        });
    }
    /** Administrative refund only before a single item is claimed. Seller funds, full buyer refund and return-to-seller are atomic. */
    CompletableFuture<Outcome> refund(long id){
        return action(c->{
            Lot l=get(c,id);if(l==null)refuse(Result.NOT_FOUND);
            if(l.status()!=Status.READY||l.buyer()==null||!l.holder().equals(l.buyer()))refuse(Result.NOT_AVAILABLE);
            debit(c,l.seller(),l.proceeds(),Result.SELLER_BALANCE);credit(c,l.buyer(),l.price());
            ledger(c,l.seller(),-l.proceeds(),"AH_REFUND_SELLER:"+id);ledger(c,l.buyer(),l.price(),"AH_REFUND_BUYER:"+id);
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_auction_lots SET holder=seller,state='READY', buyer=NULL, updated=? WHERE id=? AND state='READY' AND buyer IS NOT NULL")){
                p.setLong(1,now());p.setLong(2,id);if(p.executeUpdate()!=1)refuse(Result.STALE);
            }
            return new Outcome(Result.OK,l);
        });
    }
    CompletableFuture<Page> page(View view,UUID id,int requested){
        int page=Math.clamp(requested,0,999);
        return tx(c->{
            expire(c);
            String where=switch(view){
                case MARKET->"state='ACTIVE'";
                case MINE->"seller=? AND state='ACTIVE'";
                case MAIL->"holder=? AND state='READY'";
                case REVIEW->"state IN ('PREPARED','DELIVERING')";
                case HISTORY->"seller=? AND state='CLOSED'";
            };
            List<Lot> rows=new ArrayList<>();
            try(PreparedStatement p=c.prepareStatement("SELECT "+COLUMNS+" FROM nx_auction_lots WHERE "+where+" ORDER BY id DESC LIMIT ? OFFSET ?")){
                int i=1;if(where.contains("?"))p.setString(i++,id.toString());p.setInt(i++,PAGE_SIZE+1);p.setInt(i,(PAGE_SIZE*page));
                try(ResultSet r=p.executeQuery()){while(r.next())rows.add(lot(r));}
            }
            boolean next=rows.size()>PAGE_SIZE;if(next)rows.removeLast();
            return new Page(List.copyOf(rows),next,page);
        });
    }
}
