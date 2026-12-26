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
import java.io.IOException;

public final class PvpPlugin extends PluginBase implements Listener {
    private static final Set<String> PROTECTED_WORLDS=Set.of("nexora_hub","nexora_dungeon","nexora_event_arena");
    private final Map<UUID,Long> combat = new HashMap<>(), pearls = new HashMap<>();
    private int duration, pearlDelay, radius, logoutRetentionHours;
    private boolean logoutEnabled, reachWatch;
    private double reachThreshold;
    private CombatLogoutStore logoutStore;
    private final Set<UUID> reconnecting=new HashSet<>();
    private final Map<UUID,Player> combatSessions=new HashMap<>();
    private final Map<Player,Long> kicked=new IdentityHashMap<>();
    private final Map<UUID,ReachSample> reachSamples=new HashMap<>();
    private record ReachSample(long start,int count,double max,long lastReport) {}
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
        blocked.addAll(Set.of("spawn","hub","nexhub","home","homes","sethome","rtp","warp","warps","back","tpa","tpaccept","tp","teleport","repair","workbench","wb","anvil","perks","kit","kits","feed","heal","ec","enderchest","ah","auction","market","dungeon","dungeons","crypt","arenaevent"));
        logoutEnabled=getConfig().getBoolean("combat-logout-enabled",true);
        logoutRetentionHours=Math.clamp(getConfig().getInt("combat-logout-retention-hours",24),1,168);
        reachWatch=getConfig().getBoolean("reach-watch-enabled",true);
        reachThreshold=Math.clamp(getConfig().getDouble("reach-watch-distance",8.0),7.0,20.0);
        try{
            logoutStore=new CombatLogoutStore(getDataFolder().toPath().resolve("combat-logout.properties"));
            logoutStore.purge(System.currentTimeMillis());
        }catch(IOException e){
            logoutEnabled=false;
            getLogger().error("Combat logout storage unavailable; reconnect tagging disabled, other PvP protections remain active",e);
        }
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,()->{
            long now=System.currentTimeMillis();
            List<UUID> expired=combat.entrySet().stream().filter(e->e.getValue()<=now).map(Map.Entry::getKey).toList();
            for(UUID id:expired){combat.remove(id);combatSessions.remove(id);if(reconnecting.remove(id))clearPending(id);}
            pearls.values().removeIf(t->t<=now);kicked.values().removeIf(t->t<=now);
            reachSamples.values().removeIf(v->now-v.start()>120000&&now-v.lastReport()>120000);
        },20);
        getServer().getScheduler().scheduleRepeatingTask(this,()->{
            if(logoutStore!=null)try{logoutStore.purge(System.currentTimeMillis());}catch(IOException e){getLogger().error("Could not purge expired combat tags",e);}
        },1200);
        getLogger().info("NEXORA PvP ready");
    }
    public boolean inCombat(Player p){return remaining(combat,p)>0;}
    private int remaining(Map<UUID,Long> map,Player p){
        return (int)Math.max(0,(map.getOrDefault(p.getUniqueId(),0L)-System.currentTimeMillis()+999)/1000);
    }
    private boolean bypass(Player p){return p.hasPermission("nexora.pvp.bypass");}
    public boolean protectedLocation(Position p) {
        if(p==null || p.getLevel()==null) return false;
        if(PROTECTED_WORLDS.contains(p.getLevel().getFolderName()))return true;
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
        combat.put(p.getUniqueId(),System.currentTimeMillis()+duration*1000L);combatSessions.put(p.getUniqueId(),p);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void commands(PlayerCommandPreprocessEvent e){
        Player p=e.getPlayer();if(!inCombat(p)||bypass(p))return;
        String[] parts=e.getMessage().strip().split("\\s+",3);
        String cmd=parts[0].replaceFirst("^/","").toLowerCase(Locale.ROOT);
        if(cmd.contains(":"))cmd=cmd.substring(cmd.lastIndexOf(':')+1);
        if(Set.of("dungeon","dungeons","crypt","arenaevent").contains(cmd)&&parts.length==2&&parts[1].equalsIgnoreCase("leave"))return;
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
    private void clearPending(UUID id){
        if(logoutStore!=null)try{logoutStore.clear(id);}catch(IOException e){getLogger().error("Could not clear reconnect combat tag",e);}
    }

    /** Only records a modest remaining timer; never damages player/inventory or takes currency. */
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void kick(PlayerKickEvent e){
        // Successful kicks call quit synchronously, including kicks through vanilla or plugins.
        kicked.put(e.getPlayer(),System.currentTimeMillis()+5000);
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void death(PlayerDeathEvent e){
        UUID id=e.getEntity().getUniqueId();if(combatSessions.get(id)!=e.getEntity())return;
        combat.remove(id);combatSessions.remove(id);reconnecting.remove(id);clearPending(id);
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void join(PlayerJoinEvent e){
        Player p=e.getPlayer();UUID id=p.getUniqueId();kicked.remove(p);
        if(!logoutEnabled||logoutStore==null||bypass(p)){clearPending(id);return;}
        long now=System.currentTimeMillis();CombatLogoutStore.Pending pending=logoutStore.pending(id,now);
        if(pending==null){clearPending(id);return;}
        int secs=Math.min(duration,pending.seconds());
        combat.put(id,now+secs*1000L);combatSessions.put(id,p);reconnecting.add(id);
        p.sendMessage("§e⚔ Вы вышли из боя. Оставшееся время боя: "+secs+" сек. Предметы и монеты не потеряны.");
    }
    @EventHandler(priority=EventPriority.LOWEST)
    public void quit(PlayerQuitEvent e){
        Player p=e.getPlayer();UUID id=p.getUniqueId();
        // Nukkit fires quit even while a rejected/incomplete login is closing. Only a
        // tracked online combat session may update a pending record; a partial login cannot clear it.
        if(id==null)return;
        if(combatSessions.get(id)!=p){
            kicked.remove(p);
            if(!combatSessions.containsKey(id)){pearls.remove(id);reachSamples.remove(id);}
            return;
        }
        int left=Math.min(duration,remaining(combat,p));
        boolean wasPending=reconnecting.remove(id);
        boolean wasKicked=kicked.remove(p)!=null;
        combat.remove(id);combatSessions.remove(id);pearls.remove(id);reachSamples.remove(id);
        if(!logoutEnabled||logoutStore==null||left<=0||wasKicked||bypass(p)||!p.isAlive()){
            clearPending(id);return;
        }
        long now=System.currentTimeMillis();
        if(!getServer().isRunning()){
            // A shutdown cannot create a new punishment; preserve only an already resumed timer.
            CombatLogoutStore.Pending old=wasPending?logoutStore.pending(id,now):null;
            if(old==null){clearPending(id);return;}
            try{logoutStore.record(id,left,old.expires());}catch(IOException ex){getLogger().error("Could not preserve resumed combat tag",ex);}
            return;
        }
        try{
            logoutStore.record(id,left,now+logoutRetentionHours*3600_000L);
            getLogger().info("Combat disconnect: "+p.getName()+"; "+left+"s tag resumes on reconnect. No loss.");
        }catch(IOException ex){getLogger().error("Could not save combat disconnect tag",ex);}
    }

    /** Review-only diagnostic; high threshold and repeated accepted direct hits avoid noisy flags. */
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void reachReview(EntityDamageByEntityEvent e){
        if(!reachWatch||e.getFinalDamage()<=0||e.getCause()!=EntityDamageEvent.DamageCause.ENTITY_ATTACK||
           !(e.getDamager() instanceof Player p)||!(e.getEntity() instanceof Player target)||
           !p.isSurvival()||!target.isSurvival()||p==target||bypass(p)||p.getLevel()!=target.getLevel())return;
        double distance=p.distance(target);
        if(!Double.isFinite(distance)||distance<reachThreshold)return;
        long now=System.currentTimeMillis();UUID id=p.getUniqueId();
        ReachSample old=reachSamples.get(id);
        long start=old==null||now-old.start()>15000?now:old.start();
        int count=old==null||start!=old.start()?1:old.count()+1;
        double max=old==null||start!=old.start()?distance:Math.max(distance,old.max());
        long last=old==null?0:old.lastReport();
        if(count>=3&&now-last>60000){
            getLogger().warning("REVIEW ONLY: "+p.getName()+" accepted melee events "+count+
                    " in 15s, maximum distance "+String.format(Locale.ROOT,"%.1f",max)+" blocks. Not a ban or cheat verdict.");
            last=now;count=0;start=now;max=distance;
        }
        reachSamples.put(id,new ReachSample(start,count,max,last));
    }
    @Override public void onDisable(){
        // If a plugin is manually disabled, do not erase or create outstanding records.
        if(logoutStore!=null)try{logoutStore.purge(System.currentTimeMillis());}catch(IOException e){getLogger().error("Cannot purge combat tags",e);}
        combat.clear();combatSessions.clear();pearls.clear();reconnecting.clear();kicked.clear();reachSamples.clear();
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
            sender.sendMessage("§dNEXORA §7| §fPvP за пределами спавна. Бой "+duration+" сек.; жемчуг "+pearlDelay+" сек.; выход: остаток боевого таймера при следующем входе (без потери вещей).");return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}
        int left=remaining(combat,p);p.sendMessage(left>0?"§c⚔ Бой: "+left+" сек.":"§aВы вне боя.");return true;
    }
}
