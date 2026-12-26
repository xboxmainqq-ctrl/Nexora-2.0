package ru.nexora.nukkit;

import org.junit.jupiter.api.Test;
import ru.nexora.players.model.RankDefinition;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

final class VisualThemeTest {
    @Test void glyphsRemainOptionalAndUseDedicatedPage(){
        for(int i=0;i<32;i++){
            assertEquals("",VisualTheme.icon(false,i));
            assertTrue(VisualTheme.icon(true,i).contains(String.valueOf((char)(0xe300+i))));
            assertTrue(VisualTheme.hudIcon(true,i).contains(String.valueOf((char)(0xe320+i))));
        }
        assertThrows(IllegalArgumentException.class,()->VisualTheme.icon(true,32));
        assertEquals("КЛАН",VisualTheme.clean("§5\ue30d §fКЛАН"));
    }
    @Test void sidebarHasLegibleUniqueLinesAndAllStats(){
        for(boolean rich:new boolean[]{false,true}){
            var lines=PlayerHudService.lines(rich,"LocalPlayer",RankDefinition.get("vip"),12000,500,2,1,1,50,45,VisualTheme.zone("nexora_hub"));
            assertEquals(14,lines.size());
            assertEquals(lines.size(),new HashSet<>(lines).size());
            String all=String.join("\n",lines);
            for(String label:new String[]{"LocalPlayer","VIP","Цитадель","Монеты","12K","NXCoins","500","Убийства","Смерти","Онлайн","Пинг","/menu"}){
                assertTrue(all.contains(label),label);
            }
            if(!rich)assertFalse(all.codePoints().anyMatch(c->c>=0xe300&&c<0xe340));
            else assertTrue(all.codePoints().anyMatch(c->c==0xe321));
        }
    }
    @Test void oldCachedPackDoesNotUseMissingCompactGlyphs(){
        assertFalse(VisualTheme.versionAtLeastCompact("1.0.0"));
        assertTrue(VisualTheme.versionAtLeastCompact("1.0.1"));
        assertTrue(VisualTheme.versionAtLeastCompact("1.1.0"));
        assertFalse(VisualTheme.versionAtLeastCompact("invalid"));
    }
    @Test void specialWorldNamesStayClear(){
        assertTrue(VisualTheme.zone("nexora_dungeon").contains("Крипта"));
        assertTrue(VisualTheme.zone("nexora_event_arena").contains("Арена"));
        assertTrue(VisualTheme.zone("world").contains("Выживание"));
    }
}
