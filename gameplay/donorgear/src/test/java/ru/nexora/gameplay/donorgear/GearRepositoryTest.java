package ru.nexora.gameplay.donorgear;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.donorgear.GearRepository.*;

class GearRepositoryTest {
    @TempDir Path temp;
    final UUID owner=UUID.randomUUID(),other=UUID.randomUUID();
    static final class MutableClock extends Clock {
        Instant time=Instant.parse("2026-03-01T10:00:00Z");
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return time;}
        void advance(long seconds){time=time.plusSeconds(seconds);}
    }
    GearRepository setup(SqliteDatabaseService db,Clock clock)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        var players=new PlayerRepository(db);players.loadOrCreate(owner,"Owner").get();players.loadOrCreate(other,"Other").get();
        new GameplayRepository(db).grant(owner,2000,0).get();
        new GameplayRepository(db).grant(other,500,0).get();
        GearRepository repo=new GearRepository(db,clock);repo.initialize().get();return repo;
    }
    @Test void idempotentPaymentAndOwnerGuards()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("db"))){
            var repo=setup(db,new MutableClock());UUID serial=UUID.randomUUID();
            var a=repo.buy(owner,"sword10",serial);var b=repo.buy(owner,"sword10",serial);
            assertEquals(Result.OK,a.get().result());assertEquals(Result.OK,b.get().result());
            assertEquals(1150,repo.coins(owner).get());assertEquals(500,repo.coins(other).get());
            assertEquals(Result.STALE,repo.buy(other,"sword10",serial).get().result());
            assertEquals(Result.STALE,repo.buy(owner,"axe10",serial).get().result());
            assertEquals(Result.OWNER,repo.beginClaim(other,serial).get().result());
            var c=repo.beginClaim(owner,serial).get();
            assertEquals(Result.OK,c.result());assertEquals(Result.STALE,repo.beginClaim(owner,serial).get().result());
            assertEquals(Result.STALE,repo.refund(owner,serial).get().result());
            assertEquals(Result.STALE,repo.complete(owner,serial,"bad-marker").get().result());
            assertEquals(Result.OK,repo.complete(owner,serial,c.order().marker()).get().result());
            assertEquals(Result.STALE,repo.complete(owner,serial,c.order().marker()).get().result());
            assertEquals(State.DELIVERED,repo.lookup(serial).get().state());
        }
    }
    @Test void insufficientBalanceAndRefundAreAtomic()throws Exception{
        try(var db=new SqliteDatabaseService(temp.resolve("db"))){
            var repo=setup(db,new MutableClock());UUID serial=UUID.randomUUID();
            assertEquals(Result.BALANCE,repo.buy(other,"sword10",UUID.randomUUID()).get().result());assertEquals(500,repo.coins(other).get());
            assertEquals(Result.OK,repo.buy(owner,"sword5",serial).get().result());assertEquals(1840,repo.coins(owner).get());
            assertEquals(Result.OK,repo.refund(owner,serial).get().result());assertEquals(2000,repo.coins(owner).get());
            assertEquals(Result.STALE,repo.refund(owner,serial).get().result());
            assertEquals(Result.STALE,repo.beginClaim(owner,serial).get().result());
            assertEquals(2000,repo.coins(owner).get());
        }
    }
    @Test void crashUncertaintyPersistsAndNeverRefundsOrRetries()throws Exception{
        Path file=temp.resolve("db");UUID ready=UUID.randomUUID(), uncertain=UUID.randomUUID();MutableClock clock=new MutableClock();
        try(var db=new SqliteDatabaseService(file)){
            var r=setup(db,clock);
            assertEquals(Result.OK,r.buy(owner,"axe5",ready).get().result());
            assertEquals(Result.OK,r.buy(owner,"sword5",uncertain).get().result());
            assertEquals(Result.OK,r.beginClaim(owner,uncertain).get().result());
        }
        try(var db=new SqliteDatabaseService(file)){
            var r=new GearRepository(db,clock);r.initialize().get();
            assertEquals(1670,r.coins(owner).get());assertEquals(State.READY,r.lookup(ready).get().state());assertEquals(State.DELIVERING,r.lookup(uncertain).get().state());
            assertEquals(Result.STALE,r.refund(owner,uncertain).get().result());assertEquals(Result.STALE,r.beginClaim(owner,uncertain).get().result());
            assertEquals(1,r.page(null,true,0).get().orders().size());
            var reservation=r.beginClaim(owner,ready).get();
            assertEquals(Result.OK,r.release(owner,ready,reservation.order().marker()).get().result());
            var retry=r.beginClaim(owner,ready).get();
            assertEquals(Result.STALE,r.complete(owner,ready,reservation.order().marker()).get().result());
            assertEquals(Result.OK,r.complete(owner,ready,retry.order().marker()).get().result());
        }
    }
    private UUID delivered(GearRepository r,String sku)throws Exception{
        UUID id=UUID.randomUUID();assertEquals(Result.OK,r.buy(owner,sku,id).get().result());var reservation=r.beginClaim(owner,id).get();
        assertEquals(Result.OK,r.complete(owner,id,reservation.order().marker()).get().result());return id;
    }
    @Test void talismanCooldownForPlayerAndSerialPersistsAndDoesNotStack()throws Exception{
        Path file=temp.resolve("db");MutableClock clock=new MutableClock();UUID a,b;
        try(var db=new SqliteDatabaseService(file)){
            var r=setup(db,clock);a=delivered(r,"talisman_wind");b=delivered(r,"talisman_miner");
            assertEquals(Result.OK,r.activate(owner,a,"talisman_wind").get().result());
            assertEquals(Result.WAIT,r.activate(other,a,"talisman_wind").get().result());
            assertEquals(Result.WAIT,r.activate(owner,b,"talisman_miner").get().result());
            assertEquals(Result.STALE,r.activate(owner,UUID.randomUUID(),"talisman_wind").get().result());
        }
        try(var db=new SqliteDatabaseService(file)){
            var r=new GearRepository(db,clock);r.initialize().get();clock.advance(30);
            assertEquals(45,r.activate(other,a,"talisman_wind").get().waitSeconds());clock.advance(46);
            var unused=r.activate(other,a,"talisman_wind").get();assertEquals(Result.OK,unused.result());
            r.releaseActivation(other,a,"wrong-token").get();assertEquals(Result.WAIT,r.activate(owner,a,"talisman_wind").get().result());
            r.releaseActivation(other,a,unused.token()).get();assertEquals(Result.OK,r.activate(owner,a,"talisman_wind").get().result());
        }
    }
    @Test void headAndTalismanShareCooldownAndPotionSerialExactlyOnce()throws Exception{
        Path file=temp.resolve("db");MutableClock clock=new MutableClock();UUID potion;
        try(var db=new SqliteDatabaseService(file)){
            var r=setup(db,clock);UUID head=delivered(r,"head_zombie"),talisman=delivered(r,"talisman_wind");potion=delivered(r,"heal2");
            assertEquals(Result.OK,r.activate(owner,head,"head_zombie").get().result());
            assertEquals(Result.WAIT,r.activate(owner,talisman,"talisman_wind").get().result());
            var reservation=r.beginConsume(other,potion,"heal2").get();assertEquals(Result.OK,reservation.result());
            assertEquals(Result.STALE,r.beginConsume(owner,potion,"heal2").get().result());
            r.releaseConsume(owner,potion,reservation.token()).get(); // wrong holder cannot unlock
            assertEquals(Result.STALE,r.beginConsume(owner,potion,"heal2").get().result());
            r.releaseConsume(other,potion,reservation.token()).get(); // safe pre-write rollback
            var consumed=r.beginConsume(owner,potion,"heal2").get();assertEquals(Result.OK,consumed.result());
            assertTrue(r.finishConsume(owner,potion,consumed.token()).get());
            r.releaseConsume(owner,potion,consumed.token()).get(); // final use can never be undone
            assertEquals(Result.STALE,r.beginConsume(other,potion,"heal2").get().result());
        }
        try(var db=new SqliteDatabaseService(file)){
            var r=new GearRepository(db,clock);r.initialize().get();
            assertEquals(Result.STALE,r.beginConsume(owner,potion,"heal2").get().result());
            assertTrue(r.consumeReviews(0).get().isEmpty());
        }
    }
    @Test void combatRuneCooldownIsDurableAcrossWeaponArmorAndTransfer()throws Exception{
        Path file=temp.resolve("db");MutableClock clock=new MutableClock();UUID sword,chest;
        try(var db=new SqliteDatabaseService(file)){
            var r=setup(db,clock);sword=delivered(r,"sword5");chest=delivered(r,"chest5");
            UUID talisman=delivered(r,"talisman_wind");
            var triggered=r.triggerRune(owner,sword,"sword5").get();assertEquals(Result.OK,triggered.result());
            assertEquals(Result.WAIT,r.triggerRune(owner,chest,"chest5").get().result());
            assertEquals(Result.WAIT,r.triggerRune(other,sword,"sword5").get().result());
            assertEquals(Result.OK,r.activate(owner,talisman,"talisman_wind").get().result()); // separate cooldown family
            r.releaseRune(owner,sword,"bad-token").get();
            assertEquals(Result.WAIT,r.triggerRune(owner,sword,"sword5").get().result());
            assertEquals(Result.NOT_FOUND,r.triggerRune(owner,talisman,"talisman_wind").get().result());
        }
        try(var db=new SqliteDatabaseService(file)){
            var r=new GearRepository(db,clock);r.initialize().get();clock.advance(10);
            assertEquals(8,r.triggerRune(other,sword,"sword5").get().waitSeconds());clock.advance(9);
            assertEquals(Result.STALE,r.triggerRune(owner,sword,"sword7").get().result());
            var reserve=r.triggerRune(owner,chest,"chest5").get();assertEquals(Result.OK,reserve.result());
            r.releaseRune(owner,chest,reserve.token()).get();
            assertEquals(Result.OK,r.triggerRune(owner,sword,"sword5").get().result());
        }
    }
    @Test void allEighteenRunesHaveBoundedDurationsAndSlotTriggers(){
        long count=GearCatalog.products().stream().filter(p->p.rune()!=null).count();assertEquals(18,count);
        for(var product:GearCatalog.products()){
            var rune=product.rune();
            if(product.category()==GearCatalog.Category.WEAPON){
                assertNotNull(rune);assertEquals(GearCatalog.Trigger.ATTACK,rune.trigger());
            }else if(product.category()==GearCatalog.Category.ARMOR){
                assertNotNull(rune);assertFalse(rune.target());
                assertEquals(product.sku().startsWith("helm")?GearCatalog.Trigger.ELEMENT:product.sku().startsWith("chest")?GearCatalog.Trigger.MELEE:
                    product.sku().startsWith("legs")?GearCatalog.Trigger.PROJECTILE:GearCatalog.Trigger.FALL,rune.trigger());
            }else assertNull(rune);
            if(rune!=null){assertTrue(rune.buff().seconds()>=1&&rune.buff().seconds()<=8);assertTrue(rune.cooldown()>=18);assertTrue(rune.buff().seconds()<rune.cooldown());}
        }
        assertTrue(GearCatalog.Trigger.ELEMENT.accepts("LAVA"));assertFalse(GearCatalog.Trigger.ELEMENT.accepts("ENTITY_ATTACK"));
        assertTrue(GearCatalog.Trigger.FALL.accepts("FALL"));assertFalse(GearCatalog.Trigger.FALL.accepts("VOID"));
    }
    @Test void catalogBoundsAndDamageMath(){
        assertEquals(32,GearCatalog.products().size());
        assertEquals(32,GearCatalog.products().stream().map(GearCatalog.Product::sku).distinct().count());
        for(var p:GearCatalog.products())if(p.category()==GearCatalog.Category.POTION||p.category()==GearCatalog.Category.HEAD||p.category()==GearCatalog.Category.TALISMAN)assertFalse(p.buffs().isEmpty());
        var sword=GearCatalog.product("sword10");
        assertEquals(5,sword.nativeLevel());assertEquals(5,sword.extension());
        assertEquals(6.25,GearCatalog.weaponExtra(sword,10,10),1e-8);
        assertEquals(1.25,GearCatalog.weaponExtra(sword,10,2),1e-8);
        assertEquals(0,GearCatalog.weaponExtra(sword,10,0),1e-8);
        assertEquals(2.4,GearCatalog.armorExtra(16,10),1e-8);
        assertEquals(0,GearCatalog.armorExtra(16,-1),1e-8);
    }
    @Test void signatureBoundToSerialAndSkuAndKeySurvivesReload()throws Exception{
        Path f=temp.resolve("key");var signer=GearSigner.load(f);UUID id=UUID.randomUUID();String sig=signer.sign("sword5",id);
        assertTrue(GearSigner.load(f).verify("sword5",id,sig));assertFalse(signer.verify("sword10",id,sig));
        assertFalse(signer.verify("sword5",UUID.randomUUID(),sig));assertFalse(signer.verify("sword5",id,"forged"));
        assertFalse(new GearSigner(new byte[32]).verify("sword5",id,sig));
    }
}
