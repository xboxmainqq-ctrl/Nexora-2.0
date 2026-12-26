package ru.nexora.gameplay.spawn;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.spawn.CaseGate.Decision.*;

final class CaseGateTest {
    private final UUID a=UUID.randomUUID(),b=UUID.randomUUID();
    @Test void automaticallyOpensOnlyOncePerPhysicalEntry(){
        CaseGate g=new CaseGate(2000);
        assertEquals(OPEN,g.observe(a,"privilege",true,0));
        assertEquals(NONE,g.observe(a,"privilege",false,500));
        assertEquals(NONE,g.observe(a,"privilege",true,5000)); // menu closed but player has not left
        assertEquals(NONE,g.observe(a,null,true,5100));
        assertEquals(OPEN,g.observe(a,"privilege",true,5200));
    }
    @Test void combatOrBusyEntryIsLatchedRatherThanOpeningLater(){
        CaseGate g=new CaseGate(2000);
        assertEquals(BLOCKED,g.observe(a,"money",false,10));
        assertEquals(NONE,g.observe(a,"money",true,5000));
        assertTrue(g.tap(a,"money",true,5100)); // explicit manual tap after conflict cleared
        assertFalse(g.tap(a,"money",true,5200)); // duplicate tap blocked
        assertEquals(NONE,g.observe(a,"money",true,8000));
    }
    @Test void cooldownAppliesAcrossZonesAndRequiresAnotherEntry(){
        CaseGate g=new CaseGate(2000);
        assertEquals(OPEN,g.observe(a,"money",true,1));
        assertEquals(NONE,g.observe(a,null,true,500));
        assertEquals(BLOCKED,g.observe(a,"nxcoins",true,1000));
        assertEquals(NONE,g.observe(a,"nxcoins",true,5000));
        assertEquals(NONE,g.observe(a,null,true,5100));
        assertEquals(OPEN,g.observe(a,"nxcoins",true,5200));
    }
    @Test void playersAreIndependentAndLogoutClearsLatch(){
        CaseGate g=new CaseGate(2000);
        assertEquals(OPEN,g.observe(a,"money",true,0));
        assertEquals(OPEN,g.observe(b,"privilege",true,0));
        g.retain(Set.of(b));
        assertEquals(OPEN,g.observe(a,"money",true,100));
        assertEquals(NONE,g.observe(b,"privilege",true,5000));
        g.clear(b);assertEquals(OPEN,g.observe(b,"privilege",true,5001));
    }
    @Test void manualTapCannotBypassEligibilityAndDoesNotTriggerAutoRepeat(){
        CaseGate g=new CaseGate(2000);
        assertFalse(g.tap(a,"nxcoins",false,0));
        assertTrue(g.tap(a,"nxcoins",true,1));
        assertEquals(NONE,g.observe(a,"nxcoins",true,3000));
        assertTrue(g.tap(a,"nxcoins",true,3100));
        assertFalse(g.tap(a,"money",true,3200));
    }
}
