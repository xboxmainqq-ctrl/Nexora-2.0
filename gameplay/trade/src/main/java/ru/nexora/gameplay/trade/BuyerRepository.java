package ru.nexora.gameplay.trade;

import ru.nexora.api.database.DatabaseService;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Category;

final class BuyerRepository {
    private final DatabaseService db;
    record Stats(long quantity,long earned,long trades){}
    record Sale(Category category,int quantity,long amount){}
    record Profile(Map<Category,Stats> categories,long quantity,long earned){
        String title(){return quantity>=10000?"Мастер поставок":quantity>=2500?"Оптовик":quantity>=500?"Поставщик":quantity>=100?"Торговец":"Новичок";}
    }
    BuyerRepository(DatabaseService db){this.db=Objects.requireNonNull(db);}
    @FunctionalInterface interface Work<T>{T run(Connection c)throws Exception;}
    private <T> CompletableFuture<T> tx(Work<T> work){
        CompletableFuture<T> result=new CompletableFuture<>();
        db.execute(c->{c.setAutoCommit(false);T value;try{value=work.run(c);c.commit();}catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}result.complete(value);})
          .exceptionally(e->{result.completeExceptionally(e);return null;});
        return result;
    }
    CompletableFuture<Void> initialize(){return tx(c->{
        try(Statement s=c.createStatement()){
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_trade_buyer_progress(uuid TEXT NOT NULL,category TEXT NOT NULL,quantity INTEGER NOT NULL DEFAULT 0,earned INTEGER NOT NULL DEFAULT 0,trades INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(uuid,category))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS nx_trade_buyer_receipts(order_id TEXT PRIMARY KEY,uuid TEXT NOT NULL,amount INTEGER NOT NULL,quantity INTEGER NOT NULL)");
        }return null;
    });}
    CompletableFuture<Profile> read(UUID uuid){return tx(c->{
        Map<Category,Stats> result=new EnumMap<>(Category.class);long items=0,earned=0;
        try(PreparedStatement p=c.prepareStatement("SELECT category,quantity,earned,trades FROM nx_trade_buyer_progress WHERE uuid=?")){
            p.setString(1,uuid.toString());try(ResultSet r=p.executeQuery()){
                while(r.next()){Category cat=Category.parse(r.getString(1),null);if(cat==null)continue;Stats stats=new Stats(r.getLong(2),r.getLong(3),r.getLong(4));result.put(cat,stats);items+=stats.quantity;earned+=stats.earned;}
            }
        }
        return new Profile(Map.copyOf(result),items,earned);
    });}
    /** Existing SHOP_SELL ledger token retained. New progress and payout are one idempotent transaction. */
    CompletableFuture<Void> credit(UUID uuid,String order,List<Sale> sales){
        if(order==null||!order.matches("[0-9a-f-]{36}")||sales.isEmpty())return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid sale"));
        long amount=0;int volume=0;Map<Category,Stats> aggregate=new EnumMap<>(Category.class);
        for(Sale sale:sales){
            if(sale.category==null||sale.quantity<=0||sale.quantity>2304||sale.amount<=0||sale.amount>230400000L)return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid sale line"));
            amount+=sale.amount;volume+=sale.quantity;
            aggregate.merge(sale.category,new Stats(sale.quantity,sale.amount,1),(a,b)->new Stats(a.quantity+b.quantity,a.earned+b.earned,1));
        }
        if(volume>2304||amount>230400000L)return CompletableFuture.failedFuture(new IllegalArgumentException("Sale cap exceeded"));
        final long total=amount;final int quantity=volume;
        return tx(c->{
            try(PreparedStatement p=c.prepareStatement("SELECT uuid,amount,quantity FROM nx_trade_buyer_receipts WHERE order_id=?")){
                p.setString(1,order);try(ResultSet r=p.executeQuery()){
                    if(r.next()){
                        if(!uuid.toString().equals(r.getString(1))||total!=r.getLong(2)||quantity!=r.getInt(3))throw new SQLException("Receipt mismatch");
                        return null;
                    }
                }
            }
            String token="SHOP_SELL:"+order;
            try(PreparedStatement p=c.prepareStatement("SELECT 1 FROM nx_economy_transactions WHERE player_uuid=? AND description=?")){
                p.setString(1,uuid.toString());p.setString(2,token);try(ResultSet r=p.executeQuery()){if(r.next())throw new SQLException("Old ledger entry requires manual review");}
            }
            try(PreparedStatement p=c.prepareStatement("UPDATE nx_players SET balance=balance+? WHERE uuid=? AND balance<=?")){
                p.setLong(1,total);p.setString(2,uuid.toString());p.setLong(3,Long.MAX_VALUE-total);if(p.executeUpdate()!=1)throw new SQLException("Profile unavailable or balance full");
            }
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_economy_transactions(player_uuid,amount,transaction_type,description) VALUES (?,?,'DEPOSIT',?)")){
                p.setString(1,uuid.toString());p.setLong(2,total);p.setString(3,token);p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_trade_buyer_receipts(order_id,uuid,amount,quantity) VALUES (?,?,?,?)")){
                p.setString(1,order);p.setString(2,uuid.toString());p.setLong(3,total);p.setInt(4,quantity);p.executeUpdate();
            }
            for(var entry:aggregate.entrySet()){
                Stats stats=entry.getValue();
                try(PreparedStatement p=c.prepareStatement("INSERT INTO nx_trade_buyer_progress(uuid,category,quantity,earned,trades) VALUES (?,?,?,?,1) ON CONFLICT(uuid,category) DO UPDATE SET quantity=MIN(1000000000,quantity+excluded.quantity),earned=MIN(1000000000000,earned+excluded.earned),trades=MIN(1000000000,trades+1)")){
                    p.setString(1,uuid.toString());p.setString(2,entry.getKey().name());p.setLong(3,stats.quantity);p.setLong(4,stats.earned);p.executeUpdate();
                }
            }
            return null;
        });
    }
}
