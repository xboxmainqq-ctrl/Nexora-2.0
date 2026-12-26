package ru.nexora.gameplay.pvp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CombatLogoutStoreTest {
 @TempDir Path temp;
 @Test void reconnectDurationFrozenAndNotAdded()throws Exception{
    Path f=temp.resolve("combat.properties");UUID id=UUID.randomUUID();
    CombatLogoutStore store=new CombatLogoutStore(f);long now=1000;
    store.record(id,25,now+86_400_000);
    assertEquals(25,new CombatLogoutStore(f).pending(id,now+60000).seconds());
    store.record(id,8,now+86_400_000); // after a few online seconds then a second disconnect
    assertEquals(8,new CombatLogoutStore(f).pending(id,now+60001).seconds());
    store.clear(id);assertNull(new CombatLogoutStore(f).pending(id,now+60002));
 }
 @Test void expiredAndIndependentAccounts()throws Exception{
    Path f=temp.resolve("combat.properties");UUID a=UUID.randomUUID(),b=UUID.randomUUID();
    CombatLogoutStore store=new CombatLogoutStore(f);store.record(a,20,6000);store.record(b,12,10000);
    assertNull(store.pending(a,6000));assertEquals(12,store.pending(b,6000).seconds());
    store.purge(6000);CombatLogoutStore again=new CombatLogoutStore(f);
    assertNull(again.pending(a,0));assertEquals(12,again.pending(b,9999).seconds());
 }
 @Test void badFileFailsWithoutReplacingData()throws Exception{
    Path f=temp.resolve("combat.properties");Files.writeString(f,"not-a-uuid=broken");
    assertThrows(IOException.class,()->new CombatLogoutStore(f));assertEquals("not-a-uuid=broken",Files.readString(f));
 }
 @Test void failedWriteDoesNotChangeMemory()throws Exception{
    Path directory=temp.resolve("parent");Files.createDirectories(directory);Path f=directory.resolve("combat.properties");
    UUID id=UUID.randomUUID();CombatLogoutStore store=new CombatLogoutStore(f);store.record(id,20,5000);
    Files.delete(f);Files.delete(directory);Files.writeString(directory,"not a directory");
    assertThrows(IOException.class,()->store.record(id,12,6000));
    assertEquals(20,store.pending(id,1000).seconds());
 }
}
