package ru.nexora.gameplay.survival;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.nexora.database.SqliteDatabaseService;
import ru.nexora.database.migration.MigrationRunner;
import ru.nexora.players.storage.PlayerSchemaMigration;
import ru.nexora.players.storage.PlayerRepository;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutionException;
import static org.junit.jupiter.api.Assertions.*;

final class SurvivalStateTest {
    @TempDir Path temp;
    @Test void namedHomesKeepOldKeyAndRespectRankLimit(){
        UUID u=UUID.randomUUID();Properties p=new Properties();
        p.setProperty(u+".home","legacy");p.setProperty(HomeSlots.key(u,"base"),"new");p.setProperty(HomeSlots.key(u,"mine"),"new2");
        assertEquals(List.of("home","base","mine"),HomeSlots.names(p,u));
        assertEquals("legacy",p.getProperty(HomeSlots.key(u,"home")));
        assertTrue(HomeSlots.usable(HomeSlots.names(p,u),"home",1));
        assertFalse(HomeSlots.usable(HomeSlots.names(p,u),"base",1));
        assertTrue(HomeSlots.usable(HomeSlots.names(p,u),"base",2));
        assertFalse(HomeSlots.valid("list"));assertFalse(HomeSlots.valid("../escape"));
        p.remove(HomeSlots.key(u,"home"));assertEquals(List.of("base","mine"),HomeSlots.names(p,u));
    }
    @Test void treasuryAtomicPersistAndIdempotent()throws Exception{
        Path file=temp.resolve("vault.db");UUID clan=UUID.randomUUID(),id=UUID.randomUUID(),token=UUID.randomUUID();
        try(var db=new SqliteDatabaseService(file)){
            new MigrationRunner(db).migrate(List.of(new PlayerSchemaMigration())).get();
            var players=new PlayerRepository(db);players.loadOrCreate(id,"ClanLeader").get();players.adjustGameplay(id,100,"TEST:"+UUID.randomUUID()).get();
            var vault=new ClanVault(db);vault.initialize().get();
            assertEquals(40L,vault.move(token,clan,id,40).get());assertEquals(40L,vault.move(token,clan,id,40).get());
            assertEquals(60,players.find(id).get().orElseThrow().balance());
            assertThrows(ExecutionException.class,()->vault.move(token,clan,id,41).get());
            assertThrows(ExecutionException.class,()->vault.move(UUID.randomUUID(),clan,id,61).get());
            assertEquals(40,vault.balance(clan).get());assertEquals(60,players.find(id).get().orElseThrow().balance());
            assertThrows(ExecutionException.class,()->vault.move(UUID.randomUUID(),clan,id,-41).get());
            assertEquals(0,vault.move(UUID.randomUUID(),clan,id,-40).get());
            assertEquals(100,players.find(id).get().orElseThrow().balance());
            assertEquals(25,vault.move(UUID.randomUUID(),clan,id,25).get());
        }
        try(var db=new SqliteDatabaseService(file)){
            var vault=new ClanVault(db);vault.initialize().get();assertEquals(25,vault.balance(clan).get());
            assertEquals(0,vault.balance(UUID.randomUUID()).get());
            assertEquals(75,new PlayerRepository(db).find(id).get().orElseThrow().balance());
        }
    }
}
