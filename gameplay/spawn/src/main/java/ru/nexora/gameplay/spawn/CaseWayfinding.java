package ru.nexora.gameplay.spawn;
import cn.nukkit.Player;
import cn.nukkit.level.Level;
import cn.nukkit.level.particle.FloatingTextParticle;
import cn.nukkit.math.Vector3;
import java.util.*;

/** Nearby-client labels only. No persistent entities, no gameplay or inventory manipulation. */
final class CaseWayfinding {
    record Label(double x,double y,double z,String title,String text){}
    private final Level hub;
    private static final List<Label> LABELS=List.of(
        new Label(0.5,75,10.5,"§l§6КЕЙСЫ §e➜","§f/casewarp  §7| Восточный двор"),
        new Label(12.5,74,7.5,"§l§e➜ КЕЙСЫ","§7По восточной дороге"),
        new Label(32.5,75,0.5,"§l§e➜ КЕЙСЫ","§7Дальше к восточной стене"),
        new Label(54.5,75,6.5,"§l§6КЕЙСЫ §e▼","§7На юг к трём кейсам"),
        new Label(55.5,75,26.5,"§l§6КЕЙСЫ NEXORA","§fПодойди к цветному ковру или нажми кейс"),
        new Label(60.5,81,20.5,"§l§dПРИВИЛЕГИИ","§fФиолетовый кейс"),
        new Label(60.5,81,26.5,"§l§eМОНЕТЫ","§fЗолотой кейс"),
        new Label(60.5,81,32.5,"§l§bNXCOINS","§fБирюзовый кейс")
    );
    private final Map<UUID,Map<Label,FloatingTextParticle>> shown=new HashMap<>();
    CaseWayfinding(Level hub){this.hub=hub;}
    void tick(){
        Set<UUID> members=new HashSet<>();
        for(Player p:hub.getPlayers().values()){
            if(!p.isOnline()||!p.spawned)continue;
            UUID id=p.getUniqueId();members.add(id);
            Map<Label,FloatingTextParticle> current=shown.computeIfAbsent(id,k->new HashMap<>());
            for(Label l:LABELS){
                Vector3 pos=new Vector3(l.x,l.y,l.z);
                boolean near=p.distanceSquared(pos)<=26*26;
                FloatingTextParticle f=current.get(l);
                if(near&&f==null){
                    f=new FloatingTextParticle(pos,l.text,l.title);
                    hub.addParticle(f,p);current.put(l,f);
                }else if(!near&&f!=null){
                    f.setInvisible(true);hub.addParticle(f,p);current.remove(l);
                }
            }
        }
        shown.keySet().retainAll(members);
    }
    void clear(Player p){
        Map<Label,FloatingTextParticle> current=shown.remove(p.getUniqueId());
        if(current!=null&&p.isOnline())for(FloatingTextParticle f:current.values()){f.setInvisible(true);hub.addParticle(f,p);}
    }
    void stop(){for(Player p:hub.getPlayers().values())clear(p);shown.clear();}
}
