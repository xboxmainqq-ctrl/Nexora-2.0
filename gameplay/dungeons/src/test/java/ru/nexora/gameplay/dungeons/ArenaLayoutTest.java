package ru.nexora.gameplay.dungeons;

import org.junit.jupiter.api.Test;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.dungeons.ArenaLayout.*;

class ArenaLayoutTest {
    @Test void layoutHasFourIsolatedSolidRoomsAndSafeSpawns(){
        assertEquals(36,chunks().size());assertEquals(36,new HashSet<>(chunks()).size());
        for(int slot=0;slot<COUNT;slot++){
            int cx=center(slot);
            assertTrue(inside(slot,cx+.5,FLOOR+1,10.5));assertFalse(inside(slot,cx+20,FLOOR+1,0));
            assertNotEquals(0,block(cx,FLOOR,10));
            for(Spot p:MOBS){assertNotEquals(0,block(cx+p.x(),FLOOR,p.z()));assertEquals(0,block(cx+p.x(),FLOOR+1,p.z()));assertEquals(0,block(cx+p.x(),FLOOR+2,p.z()));}
            for(int edge=-RADIUS;edge<=RADIUS;edge++)for(int y=FLOOR+1;y<=TOP;y++){
                assertNotEquals(0,block(cx+RADIUS,y,edge));assertNotEquals(0,block(cx-RADIUS,y,edge));
                assertNotEquals(0,block(cx+edge,y,RADIUS));assertNotEquals(0,block(cx+edge,y,-RADIUS));
            }
            for(int x=-RADIUS;x<=RADIUS;x++)for(int z=-RADIUS;z<=RADIUS;z++)assertNotEquals(0,block(cx+x,TOP,z));
            assertEquals(0,block(cx+20,FLOOR,0));
        }
    }
}
