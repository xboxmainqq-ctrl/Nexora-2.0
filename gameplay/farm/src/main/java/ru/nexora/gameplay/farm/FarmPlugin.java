package ru.nexora.gameplay.farm;

import cn.nukkit.Player;
import cn.nukkit.block.*;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import java.util.*;

public final class FarmPlugin extends PluginBase implements Listener {
    private NexoraPlugin foundation;
    private int cap,wheat,carrot,potato,beetroot;
    private final Map<UUID,Long> pending=new HashMap<>();
    private final Set<UUID> busy=new HashSet<>();
    private volatile boolean active;
    @Override public void onEnable(){
        foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        saveDefaultConfig();
        cap=Math.clamp(getConfig().getInt("daily-cap",600),1,1000000);
        wheat=price("wheat",2);carrot=price("carrot",2);potato=price("potato",2);beetroot=price("beetroot",3);
        active=true;
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,this::flush,40);
        getLogger().info("NEXORA Farm ready");
    }
    private int price(String k,int d){return Math.clamp(getConfig().getInt(k,d),0,100);}
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void harvest(BlockBreakEvent e){
        Player p=e.getPlayer();Block b=e.getBlock();
        if(!active||!p.isSurvival()||e.getInstaBreak()||b.getDamage()!=7||e.getDrops().length==0)return;
        int reward=b instanceof BlockWheat?wheat:b instanceof BlockCarrot?carrot:b instanceof BlockPotato?potato:b instanceof BlockBeetroot?beetroot:0;
        if(reward>0)pending.merge(p.getUniqueId(),(long)reward,(a,c)->Math.min(10000,a+c));
    }
    private void flush(){
        for(UUID id:List.copyOf(pending.keySet())){
            if(busy.contains(id))continue;
            long amount=pending.remove(id);busy.add(id);
            foundation.rewardHarvest(id,amount,cap).whenComplete((award,error)->{
                if(!active)return;
                try{getServer().getScheduler().scheduleTask(this,()->{
                    busy.remove(id);
                    if(error!=null){getLogger().error("Farm reward failed for "+id,error);return;}
                    if(award>0)getServer().getPlayer(id).ifPresent(p->p.sendPopup("§a🌾 +"+award+" монет за урожай"));
                });}catch(RuntimeException ignored){}
            });
        }
    }
    @Override public void onDisable(){flush();active=false;}
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        sender.sendMessage("§dNEXORA §7| §aФермерство\n§fСобирай спелую пшеницу ("+wheat+"), морковь ("+carrot+"), картофель ("+potato+") и свёклу ("+beetroot+").\n§7Монеты поступают на /balance каждые 2 сек.; максимум "+cap+" в сутки UTC.");return true;
    }
}
