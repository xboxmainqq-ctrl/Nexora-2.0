package ru.nexora.gameplay.farm;

import cn.nukkit.Player;
import cn.nukkit.block.*;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.nukkit.NexoraPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import java.util.*;

public final class FarmPlugin extends PluginBase implements Listener {
    private NexoraPlugin foundation;
    private ChestUI ui;
    private final Map<UUID,Integer> goalsPending=new HashMap<>();
    private int cap,wheat,carrot,potato,beetroot;
    private final Map<UUID,Long> pending=new HashMap<>();
    private final Set<UUID> busy=new HashSet<>();
    private volatile boolean active;
    @Override public void onEnable(){
        foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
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
        if(Set.of("nexora_dungeon","nexora_event_arena").contains(p.getLevel().getFolderName()))return;
        if(!active||!p.isSurvival()||e.getInstaBreak()||b.getDamage()!=7||e.getDrops().length==0)return;
        int reward=b instanceof BlockWheat?wheat:b instanceof BlockCarrot?carrot:b instanceof BlockPotato?potato:b instanceof BlockBeetroot?beetroot:0;
        if(reward>0){pending.merge(p.getUniqueId(),(long)reward,(a,c)->Math.min(10000,a+c));goalsPending.merge(p.getUniqueId(),1,(a,c)->Math.min(10000,a+c));}
    }
    private void flush(){
        for(UUID id:List.copyOf(pending.keySet())){
            if(busy.contains(id))continue;
            long amount=pending.remove(id);int crops=goalsPending.getOrDefault(id,0);goalsPending.remove(id);busy.add(id);
            if(crops>0)foundation.gameplay().harvest(id,crops).exceptionally(e->{getLogger().error("Farm quest progress failed",e);return null;});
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
        if(cmd.getName().equals("farmer")){
            if(sender instanceof Player p){UUID id=p.getUniqueId();foundation.gameplay().wallet(id).whenComplete((w,e)->main(()->{
                Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;if(e!=null){q.sendMessage("§cНе удалось загрузить задания.");return;}
                int[] targets={16,64,160},money={50,200,600},coins={3,8,15},keys={1,1,2};List<ChestUI.Button> buttons=new ArrayList<>();
                for(int i=0;i<3;i++){final int index=i;boolean claimed=(w.claimed()&(1<<i))!=0;
                    buttons.add(new ChestUI.Button(20+i*2,296,"§aУрожай "+targets[i]+" §f"+Math.min(w.crops(),targets[i])+"/"+targets[i],r->claim(r,index),"§6"+money[i]+" монет, "+coins[i]+" NXCoins, "+keys[i]+" ключ","§7"+(claimed?"Получено":w.crops()>=targets[i]?"Нажмите получить":"Соберите спелые посевы")));
                }
                buttons.add(new ChestUI.Button(45,262,"§7Назад",r->getServer().dispatchCommand(r,"menu")));ui.open(q,"§2✦ NEXORA • ФЕРМЕР",buttons);
            }));}return true;
        }
        sender.sendMessage("§dNEXORA §7| §aФермерство\n§fСобирай спелую пшеницу ("+wheat+"), морковь ("+carrot+"), картофель ("+potato+") и свёклу ("+beetroot+").\n§7Монеты поступают на /balance каждые 2 сек.; максимум "+cap+" в сутки UTC.");return true;
    }
    private void main(Runnable r){if(active)try{getServer().getScheduler().scheduleTask(this,r);}catch(RuntimeException ignored){}}
    private void claim(Player p,int index){UUID id=p.getUniqueId();foundation.gameplay().claimFarm(id,index).whenComplete((reward,error)->main(()->{
        getServer().getPlayer(id).ifPresent(q->{if(error!=null){q.sendMessage("§eЗадание ещё не готово или уже получено.");return;}
          foundation.refreshGameplayProfile(q);q.sendMessage("§aЗадание выполнено! "+reward.message());});
    }));}
}
