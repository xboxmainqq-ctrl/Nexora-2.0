package ru.nexora.gameplay.arenaevents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.arenaevents.RoundState.*;

final class ArenaRulesTest {
    @TempDir Path temp;
    final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    private RoundState round(Mode mode,int min,int goal){
        return new RoundState(mode,0,15,30,goal,min,2);
    }
    private RoundState active(Mode mode,int min,int goal){
        RoundState r=round(mode,min,goal);
        assertNotNull(r.enroll(a,"A",0));if(min>1)assertNotNull(r.enroll(b,"B",1));
        assertTrue(r.activate(15000));return r;
    }
    @Test void registrationIsBoundedAndCannotActivateEarly(){
        RoundState r=round(Mode.CAPTURE,2,10);
        assertNotNull(r.enroll(a,"A",1));assertNull(r.enroll(a,"A",2));
        assertFalse(r.activate(15000));assertFalse(r.activate(1000));
        assertNotNull(r.enroll(b,"B",10));assertNull(r.enroll(c,"C",11));
        assertFalse(r.activate(14999));assertTrue(r.activate(15000));
        assertNull(r.enroll(c,"C",15001));
    }
    @Test void captureCountsOnlySoleOccupierAndAtMostOnceEachSecond(){
        RoundState r=active(Mode.CAPTURE,2,3);
        assertNull(r.tick(16000,Set.of(a,b)));assertEquals(0,r.get(a).score());
        assertNull(r.tick(17000,Set.of(a,c)));assertEquals(1,r.get(a).score());
        assertNull(r.tick(17000,Set.of(a)));assertEquals(1,r.get(a).score());
        assertNull(r.tick(18000,Set.of(a)));
        Outcome won=r.tick(19000,Set.of(a));
        assertEquals(a,won.winner());assertFalse(won.solo());
        assertNull(r.tick(20000,Set.of(a)));assertNull(r.claim(b,20000));assertNull(r.cancel("late"));
    }
    @Test void captureTieAndDepartedRivalCannotGenerateWinner(){
        RoundState r=active(Mode.CAPTURE,2,10);
        for(int i=1;i<=5;i++){r.tick(15000+i*2000,Set.of(a));r.tick(16000+i*2000,Set.of(b));}
        assertNull(r.tick(44999,Set.of()));assertNull(r.tick(45000,Set.of()).winner());
        RoundState r2=active(Mode.CAPTURE,2,10);r2.remove(b);
        assertNull(r2.tick(16000,Set.of(a)).winner());
    }
    @Test void mysticFirstTouchWinsAndSoloIsMarked(){
        RoundState r=active(Mode.MYSTIC,2,20);
        assertNull(r.claim(c,16000));Outcome won=r.claim(b,16000);
        assertEquals(b,won.winner());assertFalse(won.solo());assertNull(r.claim(a,16000));
        RoundState solo=active(Mode.MYSTIC,1,20);assertTrue(solo.claim(a,16000).solo());
        RoundState becameSolo=round(Mode.MYSTIC,1,20);becameSolo.enroll(a,"A",0);becameSolo.enroll(b,"B",0);assertTrue(becameSolo.activate(15000));becameSolo.remove(b);assertTrue(becameSolo.claim(a,16000).solo());
        RoundState abandoned=active(Mode.MYSTIC,2,20);abandoned.remove(b);assertNull(abandoned.claim(a,16000));
        RoundState expired=active(Mode.MYSTIC,1,20);assertNull(expired.claim(a,45000));assertNull(expired.tick(45000,Set.of()).winner());
    }
    @Test void returnPointIsDurableAndRejectsBadRecords()throws Exception{
        Path file=temp.resolve("return/points.properties");
        ReturnStore.Point point=new ReturnStore.Point("world",1.25,71,2.5,90,10);
        ReturnStore first=new ReturnStore(file);first.remember(a,point);
        ReturnStore reopened=new ReturnStore(file);assertEquals(point,reopened.get(a));
        reopened.forget(a);assertNull(new ReturnStore(file).get(a));
        assertThrows(IllegalArgumentException.class,()->new ReturnStore.Point("nexora_event_arena",1,2,3,0,0));
        Files.writeString(file,"invalid=record");assertThrows(java.io.IOException.class,()->new ReturnStore(file));
        assertEquals("invalid=record",Files.readString(file));
    }
}
