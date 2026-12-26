package ru.nexora.gameplay.pvp;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.projectile.*;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.*;
import cn.nukkit.level.*;
import cn.nukkit.plugin.PluginBase;
import java.util.*;

public final class PvpPlugin extends PluginBase implements Listener {
    private final Map<UUID,Long> combat = new HashMap<>(), pearls = new HashMap<>();
    private int duration, pearlDelay, radius;
    private Set<String> blocked;
    private java.util.function.BiPredicate<UUID,UUID> allies=(a,b)->false;
    public void setAllyCheck(java.util.function.BiPredicate<UUID,UUID> check){allies=Objects.requireNonNull(check);}
    @Override public void onEnable() {
        saveDefaultConfig();
        duration=Math.clamp(getConfig().getInt("combat-seconds",30),5,120);
        pearlDelay=Math.clamp(getConfig().getInt("pearl-cooldown-seconds",15),1,120);
        radius=Math.clamp(getConfig().getInt("spawn-radius",48),0,256);
        blocked=new HashSet<>();
        for(String s:getConfig().getStringList("blocked-commands")) blocked.add(s.toLowerCase(Locale.ROOT));
        blocked.addAll(Set.of("spawn","hub","nexhub","home","rtp","warp","warps","back","tpa","tpaccept"));
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,()->{
            long now=System.currentTimeMillis();
            combat.values().removeIf(t->t<=now); pearls.values().removeIf(t->t<=now);
        },200);
        getLogger().info("NEXORA PvP ready");
    }
    public boolean inCombat(Player p){return remaining(combat,p)>0;}
    private int remaining(Map<UUID,Long> map,Player p){
        return (int)Math.max(0,(map.getOrDefault(p.getUniqueId(),0L)-System.currentTimeMillis()+999)/1000);
    }
    private boolean bypass(Player p){return p.hasPermission("nexora.pvp.bypass");}
    public boolean protectedLocation(Position p) {
        if(p==null || p.getLevel()==null) return false;
        if(p.getLevel().getFolderName().equals("nexora_hub"))return true;
        if(radius==0)return false;
        String world=getConfig().getString("spawn-world","");
        Level spawn=world.isBlank()?getServer().getDefaultLevel():getServer().getLevelByName(world);
        if(spawn==null || spawn!=p.getLevel()) return false;
        Position s=spawn.getSpawnLocation();double dx=p.x-s.x,dz=p.z-s.z;
        return dx*dx+dz*dz<=radius*radius;
    }
    private Player attacker(EntityDamageByEntityEvent e){
        Entity d=e.getDamager();
        if(d instanceof Player p)return p;
        if(d instanceof EntityProjectile shot && shot.shootingEntity instanceof Player p)return p;
        return null;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void protectDamage(EntityDamageByEntityEvent e){
        if(!(e.getEntity() instanceof Player victim))return;
        Player attacker=attacker(e);
        if(attacker==null || attacker==victim)return;
        if(allies.test(attacker.getUniqueId(),victim.getUniqueId())){e.setCancelled(true);attacker.sendMessage("§eОгонь по соклановцам отключён.");return;}
        if(protectedLocation(victim)||protectedLocation(attacker)){
            e.setCancelled(true); attacker.sendMessage("§cPvP запрещено на спавне.");
        }
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void tag(EntityDamageByEntityEvent e){
        if(!(e.getEntity() instanceof Player victim) || e.getFinalDamage()<=0)return;
        Player attacker=attacker(e);if(attacker==null || attacker==victim)return;
        tag(attacker);tag(victim);
    }
    private void tag(Player p){
        if(bypass(p))return;
        if(!inCombat(p))p.sendMessage("§c⚔ Бой! Не выходите и не телепортируйтесь.");
        combat.put(p.getUniqueId(),System.currentTimeMillis()+duration*1000L);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void commands(PlayerCommandPreprocessEvent e){
        Player p=e.getPlayer();if(!inCombat(p)||bypass(p))return;
        String cmd=e.getMessage().strip().split("\\s+",2)[0].replaceFirst("^/","").toLowerCase(Locale.ROOT);
        if(cmd.contains(":"))cmd=cmd.substring(cmd.lastIndexOf(':')+1);
        if(blocked.contains(cmd)){e.setCancelled(true);p.sendMessage("§cВ бою нельзя: "+remaining(combat,p)+" сек.");}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void movement(PlayerMoveEvent e){
        if(inCombat(e.getPlayer())&&!bypass(e.getPlayer())&&!protectedLocation(e.getFrom())&&protectedLocation(e.getTo())){
            e.setCancelled(true);
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void teleport(PlayerTeleportEvent e){
        Player p=e.getPlayer();if(!inCombat(p)||bypass(p))return;
        var cause=e.getCause();
        if(protectedLocation(e.getTo()) || (cause!=PlayerTeleportEvent.TeleportCause.ENDER_PEARL && cause!=PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT)){
            e.setCancelled(true);p.sendMessage("§cТелепортация в бою запрещена.");
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void pearlCheck(ProjectileLaunchEvent e){
        if(e.getEntity() instanceof EntityEnderPearl && e.getShooter() instanceof Player p && !bypass(p) && remaining(pearls,p)>0){
            e.setCancelled(true);p.sendMessage("§eЖемчуг: "+remaining(pearls,p)+" сек.");
        }
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void pearlRecord(ProjectileLaunchEvent e){
        if(e.getEntity() instanceof EntityEnderPearl && e.getShooter() instanceof Player p && !bypass(p))
            pearls.put(p.getUniqueId(),System.currentTimeMillis()+pearlDelay*1000L);
    }
    @EventHandler public void death(PlayerDeathEvent e){combat.remove(e.getEntity().getUniqueId());}
    @EventHandler public void quit(PlayerQuitEvent e){
        if(inCombat(e.getPlayer()))getLogger().warning("Combat logout: "+e.getPlayer().getName());
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e){if(!bypass(e.getPlayer())&&protectedLocation(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void placeBlock(BlockPlaceEvent e){if(!bypass(e.getPlayer())&&protectedLocation(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void explode(EntityExplodeEvent e){
        e.getBlockList().removeIf(this::protectedLocation);
        if(e.getIgnitions()!=null)e.getIgnitions().removeIf(this::protectedLocation);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void blockExplosion(BlockExplodeEvent e){
        e.getAffectedBlocks().removeIf(this::protectedLocation);
        if(e.getIgnitions()!=null)e.getIgnitions().removeIf(this::protectedLocation);
    }
    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(cmd.getName().equals("pvprules")){
            sender.sendMessage("§dNEXORA §7| §fPvP за пределами спавна. Бой "+duration+" сек.; жемчуг "+pearlDelay+" сек.; выход в бою фиксируется.");return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}
        int left=remaining(combat,p);p.sendMessage(left>0?"§c⚔ Бой: "+left+" сек.":"§aВы вне боя.");return true;
    }
}
