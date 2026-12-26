package ru.nexora.gameplay.npcs;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.event.*;
import cn.nukkit.event.level.LevelUnloadEvent;
import cn.nukkit.event.player.PlayerInteractEntityEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.level.*;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.math.Vector3;
import cn.nukkit.nbt.tag.CompoundTag;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.pvp.PvpPlugin;
import java.nio.file.*;
import java.util.*;

public final class NpcPlugin extends PluginBase implements Listener {
    private static final String WORLD="nexora_hub", MARKER="nexora-hub-layout-v1", TAG="NEXORA_NPC_ID";
    private static final String PREFIX="§5NEXORA §8» §r";
    private static final int FLOOR=70;
    private final Map<String,NpcEntity> npcs=new LinkedHashMap<>();
    private final Map<UUID,Long> cooldown=new HashMap<>();
    private final Set<String> warned=new HashSet<>();
    private PvpPlugin pvp;
    private Path marker;
    private Level hub;
    private HubPins pins;
    private int lastCount=-1;

    @Override public void onEnable(){
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        marker=Path.of(getServer().getDataPath(),"worlds",WORLD,MARKER);
        getServer().getPluginManager().registerEvents(this,this);
        reconcile();
        getServer().getScheduler().scheduleRepeatingTask(this,this::reconcile,100);
    }
    @Override public void onDisable(){clear();cooldown.clear();warned.clear();}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void unload(LevelUnloadEvent e){if(e.getLevel()==hub)clear();}
    @EventHandler public void quit(PlayerQuitEvent e){cooldown.remove(e.getPlayer().getUniqueId());}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void interact(PlayerInteractEntityEvent e){
        if(e.getEntity() instanceof NpcEntity npc){
            e.setCancelled(true);
            open(e.getPlayer(),npc);
        }
    }

    private void clear(){
        for(NpcEntity npc:npcs.values())if(!npc.isClosed())npc.close();
        npcs.clear();
        if(pins!=null)pins.close();
        hub=null;pins=null;lastCount=-1;
    }
    private void reconcile(){
        long now=System.currentTimeMillis();cooldown.values().removeIf(t->t<=now);
        Level target=getServer().getLevelByName(WORLD);
        if(!Files.isRegularFile(marker)||target==null||target==getServer().getDefaultLevel()){
            if(hub!=null)clear();
            if(lastCount!=0){getLogger().info("NPC waiting for completed independent NEXORA hub");lastCount=0;}
            return;
        }
        if(hub!=target){clear();hub=target;pins=new HubPins(hub);}
        // Non-persistent by design. Only tagged NEXORA NPC objects ever get cleaned up.
        for(Entity e:hub.getEntities()){
            if(e.getClass().getName().equals(NpcEntity.class.getName())&&e.namedTag!=null&&
                    e.namedTag.contains(TAG)&&npcs.get(e.namedTag.getString(TAG))!=e)e.close();
        }
        for(Station s:Station.ALL){
            NpcEntity old=npcs.get(s.id());
            if(valid(s,old))continue;
            if(old!=null&&!old.isClosed())old.close();
            npcs.remove(s.id());
            try{
                if(!pins.pin(s.x()>>4,s.z()>>4))throw new IllegalStateException("Missing existing NPC chunk");
                BaseFullChunk chunk=hub.getChunkIfLoaded(s.x()>>4,s.z()>>4);
                if(chunk==null||!chunk.isGenerated()||!chunk.isPopulated())throw new IllegalStateException("Incomplete NPC chunk");
                if(!hub.getBlock(s.x(),FLOOR,s.z()).isSolid()||
                    !hub.getBlock(s.x(),FLOOR+1,s.z()).isAir()||
                    !hub.getBlock(s.x(),FLOOR+2,s.z()).isAir())throw new IllegalStateException("NPC position blocked");
                Location loc=new Location(s.x()+.5,FLOOR+1,s.z()+.5,s.yaw(),0,hub);
                CompoundTag tag=Entity.getDefaultNBT(loc,new Vector3(),s.yaw(),0)
                    .putBoolean("Invulnerable",true).putBoolean("OnGround",true)
                    .putString(TAG,s.id()).putString("NameTag",s.label())
                    .putCompound(NpcSkin.create(s));
                NpcEntity npc=new NpcEntity(chunk,tag,this,s);
                if(!npc.getSkin().isValid()||npc.getSkin().isFullyTransparent()){
                    npc.close();throw new IllegalStateException("Invalid skin atlas");
                }
                npcs.put(s.id(),npc);
                npc.spawnToAll();warned.remove(s.id());
            }catch(RuntimeException e){
                if(warned.add(s.id()))getLogger().warning("NPC "+s.id()+" not spawned: "+e.getMessage());
            }
        }
        int count=verifiedCount();
        if(count!=lastCount){getLogger().info("NEXORA NPC: "+count+"/"+Station.ALL.size()+" guides active, valid skins and fixed positions");lastCount=count;}
    }
    private boolean valid(Station s,NpcEntity npc){
        return npc!=null&&!npc.isClosed()&&npc.isAlive()&&npc.getLevel()==hub&&hub.getEntity(npc.getId())==npc&&
                !npc.canBeSavedWithChunk()&&npc.isImmobile()&&npc.station()==s&&
                Math.abs(npc.x-s.x()-.5)<.01&&Math.abs(npc.z-s.z()-.5)<.01&&Math.abs(npc.y-FLOOR-1)<.01;
    }
    int verifiedCount(){
        if(hub==null)return 0;
        int n=0;
        for(Station s:Station.ALL)if(valid(s,npcs.get(s.id())))n++;
        return n;
    }
    private boolean canOpen(Player p,NpcEntity npc){
        return isEnabled()&&hub!=null&&p.isOnline()&&!p.isSpectator()&&p.getLevel()==hub&&npc.station()!=null&&
                npcs.get(npc.station().id())==npc&&valid(npc.station(),npc)&&
                p.distanceSquared(npc)<=36&&!pvp.inCombat(p);
    }
    void open(Player p,NpcEntity npc){
        if(!canOpen(p,npc))return;
        UUID id=p.getUniqueId();long now=System.currentTimeMillis();
        if(now<cooldown.getOrDefault(id,0L))return;
        cooldown.put(id,now+900);
        String action=npc.station().action();
        // Dispatch from a scheduled task to avoid opening a chest during the interaction packet.
        getServer().getScheduler().scheduleTask(this,()->{
            if(!canOpen(p,npc))return;
            if(getServer().getCommandMap().getCommand(action.split(" ",2)[0])==null){
                p.sendMessage(PREFIX+"§eЭтот проводник пока недоступен.");return;
            }
            // Only a fixed server-defined player command, no elevation or editable NPC actions.
            getServer().dispatchCommand(p,action);
        });
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(args.length>1||(args.length==1&&!Set.of("status","refresh").contains(args[0].toLowerCase(Locale.ROOT))))return false;
        if(!sender.hasPermission("nexora.npcs.admin"))return true;
        if(args.length==1&&args[0].equalsIgnoreCase("refresh")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage(PREFIX+"§cОбновление только из консоли.");return true;}
            reconcile();
        }
        int runtime=0,skins=0;
        if(hub!=null)for(Entity e:hub.getEntities())if(e instanceof NpcEntity npc&&!npc.isClosed()){
            runtime++;if(npc.getSkin().isValid()&&!npc.getSkin().isFullyTransparent())skins++;
        }
        long available=Station.ALL.stream().filter(s->getServer().getCommandMap().getCommand(s.action().split(" ",2)[0])!=null).count();
        sender.sendMessage(PREFIX+"Проводники: "+verifiedCount()+"/"+Station.ALL.size()+
            ", сущности: "+runtime+", валидные скины: "+skins+", команды: "+available+"/"+Station.ALL.size()+", мир: "+(hub==null?"ожидание":WORLD)+".");
        return true;
    }
}
