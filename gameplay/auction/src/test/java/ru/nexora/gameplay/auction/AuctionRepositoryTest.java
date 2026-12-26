package ru.nexora.gameplay.auction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.auction.AuctionRepository.*;

class AuctionRepositoryTest {
    @TempDir Path temp;
    static final class MutableClock extends Clock{
        Instant instant=Instant.parse("2026-03-01T10:00:00Z");
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return instant;}
        void advance(Duration d){instant=instant.plus(d);}
    }
    private final UUID seller=UUID.randomUUID(),buyer=UUID.randomUUID(),other=UUID.randomUUID();
    private final Limits limits=new Limits(5,48,10,1000,30,10000000);
    private void players(SqliteDatabaseService db)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        var p=new PlayerRepository(db);p.loadOrCreate(seller,"Seller").get();p.loadOrCreate(buyer,"Buyer").get();p.loadOrCreate(other,"Other").get();
        p.changeBalance(buyer,1000,"seed").get();p.changeBalance(other,1000,"seed").get();
    }
    private AuctionRepository setup(SqliteDatabaseService db,Clock clock)throws Exception{
        players(db);var r=new AuctionRepository(db,limits,clock);r.initialize().get();return r;
    }
    private long balance(SqliteDatabaseService db,UUID id)throws Exception{return new PlayerRepository(db).find(id).get().orElseThrow().balance();}
    private byte[] raw(){return new byte[]{1,3,7,9};}
    private Lot prepare(AuctionRepository r,long price)throws Exception{
        Outcome o=r.prepare(seller,"Seller","Diamond",264,5,raw(),price).get();
        assertEquals(Result.OK,o.result());return o.lot();
    }
    private Lot active(AuctionRepository r,long price)throws Exception{
        Lot l=prepare(r,price);assertEquals(Result.OK,r.activate(l.id(),seller).get().result());return l;
    }
    @Test void concurrentBuyChargesOneBuyerAndCreditsOfflineSellerExactlyOnce()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("buy.db"))){
            var r=setup(db,new MutableClock());Lot l=active(r,101);
            assertEquals(Result.OWN_ITEM,r.buy(l.id(),seller).get().result());
            var a=r.buy(l.id(),buyer);var b=r.buy(l.id(),other);
            assertEquals(Result.OK,a.get().result());assertEquals(Result.NOT_AVAILABLE,b.get().result());
            assertEquals(899,balance(db,buyer));assertEquals(1000,balance(db,other));assertEquals(95,balance(db,seller));
            assertEquals(Status.READY,r.read(l.id()).get().lot().status());
            assertArrayEquals(raw(),r.page(View.MAIL,buyer,0).get().lots().getFirst().item());
            assertTrue(r.page(View.MARKET,buyer,0).get().lots().isEmpty());
            assertEquals(Result.NOT_OWNER,r.beginClaim(l.id(),seller).get().result());
            Outcome claim=r.beginClaim(l.id(),buyer).get();assertEquals(Result.OK,claim.result());assertTrue(claim.lot().marker().startsWith("CLAIM:"));
            assertEquals(Result.STALE,r.beginClaim(l.id(),buyer).get().result());
            assertEquals(Result.OK,r.finishClaim(l.id(),buyer,claim.lot().marker()).get().result());
            assertEquals(Result.STALE,r.finishClaim(l.id(),buyer,claim.lot().marker()).get().result());
            assertTrue(r.page(View.MAIL,buyer,0).get().lots().isEmpty());
        }
    }
    @Test void notEnoughCoinsAndExpiredLotNeverDebit()throws Exception{
        var clock=new MutableClock();
        try(var db=new SqliteDatabaseService(temp.resolve("expiry.db"))){
            var r=setup(db,clock);Lot expensive=active(r,1500);
            assertEquals(Result.BALANCE,r.buy(expensive.id(),buyer).get().result());assertEquals(1000,balance(db,buyer));assertEquals(0,balance(db,seller));
            Lot l=active(r,40);clock.advance(Duration.ofHours(48));assertEquals(2,r.expire().get());
            assertEquals(Result.NOT_AVAILABLE,r.buy(l.id(),buyer).get().result());
            assertEquals(2,r.page(View.MAIL,seller,0).get().lots().size());
            assertEquals(1000,balance(db,buyer));assertEquals(0,balance(db,seller));
        }
    }
    @Test void restartKeepsPreparedAndDeliveringQuarantinedAndReadyDurable()throws Exception{
        Path file=temp.resolve("restart.db");MutableClock clock=new MutableClock();long preparing,uncertain,ready;
        try(var db=new SqliteDatabaseService(file)){
            var r=setup(db,clock);preparing=prepare(r,50).id();Lot l=active(r,70);uncertain=l.id();
            assertEquals(Result.OK,r.buy(uncertain,buyer).get().result());assertEquals(Result.OK,r.beginClaim(uncertain,buyer).get().result());
            Lot c=active(r,50);ready=c.id();assertEquals(Result.OK,r.cancel(ready,seller).get().result());
        }
        try(var db=new SqliteDatabaseService(file)){
            var r=new AuctionRepository(db,limits,clock);r.initialize().get();
            assertEquals(Status.PREPARED,r.read(preparing).get().lot().status());assertEquals(Status.DELIVERING,r.read(uncertain).get().lot().status());
            assertEquals(Result.STALE,r.beginClaim(uncertain,buyer).get().result());assertEquals(Result.NOT_AVAILABLE,r.buy(preparing,other).get().result());
            assertEquals(2,r.page(View.REVIEW,null,0).get().lots().size());
            assertEquals(ready,r.page(View.MAIL,seller,0).get().lots().getFirst().id());assertEquals(930,balance(db,buyer));
            Outcome first=r.beginClaim(ready,seller).get();assertEquals(Result.OK,first.result());
            assertEquals(Result.OK,r.releaseClaim(ready,seller,first.lot().marker()).get().result());
            Outcome next=r.beginClaim(ready,seller).get();assertEquals(Result.OK,next.result());
            assertEquals(Result.STALE,r.finishClaim(ready,seller,first.lot().marker()).get().result());
            assertEquals(Result.STALE,r.releaseClaim(ready,seller,first.lot().marker()).get().result());
            assertEquals(Result.OK,r.finishClaim(ready,seller,next.lot().marker()).get().result());
        }
    }
    @Test void refundAtomicAndNoRepeatOrPostDeliveryRefund()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("refund.db"))){
            var r=setup(db,new MutableClock());Lot l=active(r,100);assertEquals(Result.OK,r.buy(l.id(),buyer).get().result());
            assertEquals(95,balance(db,seller));assertEquals(900,balance(db,buyer));
            assertEquals(Result.OK,r.refund(l.id()).get().result());assertEquals(0,balance(db,seller));assertEquals(1000,balance(db,buyer));
            assertEquals(Result.NOT_AVAILABLE,r.refund(l.id()).get().result());assertEquals(l.id(),r.page(View.MAIL,seller,0).get().lots().getFirst().id());
            Lot l2=active(r,100);assertEquals(Result.OK,r.buy(l2.id(),buyer).get().result());assertEquals(Result.OK,r.beginClaim(l2.id(),buyer).get().result());
            assertEquals(Result.NOT_AVAILABLE,r.refund(l2.id()).get().result());assertEquals(900,balance(db,buyer));
        }
    }
    @Test void sellerSpendingProceedsPreventsRefundWithoutAnyMutation()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("spent.db"))){
            var r=setup(db,new MutableClock());Lot l=active(r,100);assertEquals(Result.OK,r.buy(l.id(),buyer).get().result());
            new PlayerRepository(db).changeBalance(seller,-95,"spent").get();assertEquals(Result.SELLER_BALANCE,r.refund(l.id()).get().result());
            assertEquals(900,balance(db,buyer));assertEquals(0,balance(db,seller));
            assertEquals(buyer,r.read(l.id()).get().lot().holder());assertEquals(Status.READY,r.read(l.id()).get().lot().status());
        }
    }
    @Test void capAbortAndPaging()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("cap.db"))){
            var r=setup(db,new MutableClock());Lot prep=prepare(r,1);
            for(int i=0;i<9;i++)active(r,20+i);
            assertEquals(Result.LIMIT,r.prepare(seller,"Seller","Stone",1,1,raw(),1).get().result());
            assertEquals(Result.OK,r.abort(prep.id(),seller).get().result());assertEquals(Result.STALE,r.activate(prep.id(),seller).get().result());
            assertEquals(0,r.fee(1));assertEquals(1,r.fee(2));
            active(r,30);assertEquals(10,r.page(View.MINE,seller,0).get().lots().size());
            for(UUID u:List.of(buyer,other))for(int i=0;i<10;i++){
                Lot l=r.prepare(u,"Person","Block",4,1,raw(),5).get().lot();
                assertEquals(Result.OK,r.activate(l.id(),u).get().result());
            }
            Page first=r.page(View.MARKET,buyer,0).get(),second=r.page(View.MARKET,buyer,1).get();
            assertEquals(28,first.lots().size());assertTrue(first.next());assertEquals(2,second.lots().size());assertFalse(second.next());
            assertTrue(first.lots().getLast().id()>second.lots().getFirst().id());
        }
    }
    @Test void ledgerFailureRollsBackBothBalancesAndEscrowOwnership()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            var r=setup(db,new MutableClock());Lot l=active(r,100);
            db.execute(c->{try(var s=c.createStatement()){s.executeUpdate("CREATE TRIGGER reject_auction BEFORE INSERT ON nx_economy_transactions WHEN NEW.description LIKE 'AH_SELL:%' BEGIN SELECT RAISE(ABORT,'simulated disk/ledger failure'); END;");}}).get();
            assertThrows(ExecutionException.class,()->r.buy(l.id(),buyer).get());assertEquals(1000,balance(db,buyer));
            assertEquals(0,balance(db,seller));assertEquals(Status.ACTIVE,r.read(l.id()).get().lot().status());
            db.execute(c->{try(var s=c.createStatement()){s.executeUpdate("DROP TRIGGER reject_auction");}}).get();
            assertEquals(Result.OK,r.buy(l.id(),buyer).get().result());assertEquals(900,balance(db,buyer));assertEquals(95,balance(db,seller));
        }
    }
}
