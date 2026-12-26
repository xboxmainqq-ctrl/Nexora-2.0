package ru.nexora.gameplay.trade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.trade.TradeCatalog.Category;

class BuyerRepositoryTest {
    @TempDir Path temp;
    private BuyerRepository setup(SqliteDatabaseService db,UUID id)throws Exception{
        new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration(),new RankSchemaMigration(),new GameplaySchemaMigration())).get();
        new PlayerRepository(db).loadOrCreate(id,"BuyerTest").get();
        var repo=new BuyerRepository(db);repo.initialize().get();return repo;
    }
    @Test void bulkCreditsTwoCategoriesAndOneLedgerEntryExactlyOnceAcrossRestart()throws Exception{
        UUID player=UUID.randomUUID();String order=UUID.randomUUID().toString();Path file=temp.resolve("bulk.db");
        var sales=List.of(new BuyerRepository.Sale(Category.BLOCKS,64,64),new BuyerRepository.Sale(Category.FARM,128,256),
            new BuyerRepository.Sale(Category.FARM,16,32));
        try(var db=new SqliteDatabaseService(file)){
            BuyerRepository repo=setup(db,player);
            var first=repo.credit(player,order,sales);var repeat=repo.credit(player,order,sales);first.get();repeat.get();
            assertEquals(352,new PlayerRepository(db).find(player).get().orElseThrow().balance());
            var profile=repo.read(player).get();assertEquals(208,profile.quantity());assertEquals(352,profile.earned());assertEquals("Торговец",profile.title());
            assertEquals(144,profile.categories().get(Category.FARM).quantity());assertEquals(1,profile.categories().get(Category.FARM).trades());
        }
        try(var db=new SqliteDatabaseService(file)){
            BuyerRepository repo=setup(db,player);repo.credit(player,order,sales).get();
            assertEquals(352,new PlayerRepository(db).find(player).get().orElseThrow().balance());
            db.execute(c->{try(var p=c.prepareStatement("SELECT COUNT(*) FROM nx_economy_transactions WHERE description=?")){
                p.setString(1,"SHOP_SELL:"+order);try(var r=p.executeQuery()){r.next();assertEquals(1,r.getInt(1));}
            }}).get();
            assertThrows(ExecutionException.class,()->repo.credit(player,order,List.of(new BuyerRepository.Sale(Category.BLOCKS,1,1))).get());
        }
    }
    @Test void invalidSaleOrBalanceFailureNeverChangesProgressAndCanRetry()throws Exception{
        UUID player=UUID.randomUUID();String order=UUID.randomUUID().toString();
        try(var db=new SqliteDatabaseService(temp.resolve("rollback.db"))){
            BuyerRepository repo=setup(db,player);
            assertThrows(ExecutionException.class,()->repo.credit(player,order,List.of(new BuyerRepository.Sale(Category.BLOCKS,2305,2305))).get());
            db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_players SET balance=? WHERE uuid=?")){
                p.setLong(1,Long.MAX_VALUE);p.setString(2,player.toString());p.executeUpdate();
            }}).get();
            var sale=List.of(new BuyerRepository.Sale(Category.BLOCKS,64,64));
            assertThrows(ExecutionException.class,()->repo.credit(player,order,sale).get());
            assertEquals(0,repo.read(player).get().quantity());
            db.execute(c->{try(var p=c.prepareStatement("UPDATE nx_players SET balance=0 WHERE uuid=?")){p.setString(1,player.toString());p.executeUpdate();}}).get();
            repo.credit(player,order,sale).get();assertEquals(64,repo.read(player).get().quantity());
            assertEquals(64,new PlayerRepository(db).find(player).get().orElseThrow().balance());
        }
    }
}
