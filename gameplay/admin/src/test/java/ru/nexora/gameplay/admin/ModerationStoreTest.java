package ru.nexora.gameplay.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ModerationStoreTest {
 @TempDir Path temp;
 Path legacy(){return temp.resolve("mutes.properties");}
 @Test void migrationPreservesLegacyAndState()throws Exception{
    UUID id=UUID.randomUUID();Files.writeString(legacy(),id+"=6000");
    Path f=temp.resolve("moderation.properties");
    ModerationStore s=new ModerationStore(f,legacy());
    assertNotNull(s.active("mute",id,1000));assertNull(s.active("mute",id,6000));
    s.record("unmute",id,"Nick","Mod",2000,0,"Снятие");
    assertNull(new ModerationStore(f,legacy()).active("mute",id,2001));
    assertEquals(id+"=6000",Files.readString(legacy()));
 }
 @Test void atomicStateHistoryAndExpiry()throws Exception{
    UUID id=UUID.randomUUID(),b=UUID.randomUUID();Path f=temp.resolve("moderation.properties");
    ModerationStore s=new ModerationStore(f,legacy());
    s.record("mute",id,"Nick","Moderator",1000,8000,"тест: причина");
    s.record("tempban",id,"Nick","Moderator",2000,10000,"ограничение");
    s.record("kick",b,"Other","Console",3000,0,"кик");
    s=new ModerationStore(f,legacy());
    assertEquals("тест: причина",s.active("mute",id,7999).reason());
    assertNull(s.active("mute",id,8000));assertNotNull(s.active("ban",id,9999));
    assertEquals("kick",s.history(null,1,1).get(0).action());
    assertEquals("tempban",s.history("nick",1,1).get(0).action());
    assertEquals("mute",s.history("nick",2,1).get(0).action());
    s.record("unban",id,"Nick","Console",9000,0,"снято");
    assertNull(new ModerationStore(f,legacy()).active("ban",id,9000));
    assertEquals(4,new ModerationStore(f,legacy()).history(null,1,10).size());
 }
 @Test void purgeRemovesStateButLeavesHistory()throws Exception{
    UUID id=UUID.randomUUID();Path f=temp.resolve("moderation.properties");ModerationStore s=new ModerationStore(f,legacy());
    s.record("tempban",id,"Nick","Console",1000,2000,"причина");s.purge(2001);
    var again=new ModerationStore(f,legacy());
    assertNull(again.active("ban",id,0));assertEquals(1,again.history(null,1,10).size());
 }
 @Test void failedWriteDoesNotMutateStateOrHistory()throws Exception{
    Path parent=temp.resolve("parent");Files.createDirectories(parent);Path f=parent.resolve("moderation.properties");
    ModerationStore s=new ModerationStore(f,legacy());UUID id=UUID.randomUUID();
    s.record("mute",id,"Nick","Mod",1000,6000,"cause");
    Files.delete(f);Files.delete(parent);Files.writeString(parent,"not dir");
    assertThrows(IOException.class,()->s.record("unmute",id,"Nick","Mod",3000,0,"reason"));
    assertNotNull(s.active("mute",id,3000));assertEquals(1,s.history(null,1,10).size());
 }
 @Test void malformedDataNotOverwritten()throws Exception{
    Path f=temp.resolve("moderation.properties");Files.writeString(f,"sequence=broken");
    assertThrows(IOException.class,()->new ModerationStore(f,legacy()));
    assertEquals("sequence=broken",Files.readString(f));
 }
}
