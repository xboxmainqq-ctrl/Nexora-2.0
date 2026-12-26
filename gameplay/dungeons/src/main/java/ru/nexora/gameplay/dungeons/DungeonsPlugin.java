package ru.nexora.gameplay.dungeons;

import cn.nukkit.Player;
import cn.nukkit.command.*;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.EntityLiving;
import cn.nukkit.entity.BaseEntity;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.*;
import cn.nukkit.event.inventory.InventoryPickupItemEvent;
import cn.nukkit.item.Item;
import cn.nukkit.level.*;
import cn.nukkit.level.particle.DustParticle;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import java.util.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.dungeons.DungeonRepository.*;
import static ru.nexora.gameplay.dungeons.ArenaLayout.*;

public final class DungeonsPlugin extends PluginBase implements Listener {
    static final String MOB_TAG="nx_dungeon_run";
    static final int TIMEOUT=10*60;
    static final List<List<String>> WAVES=List.of(List.of("Zombie","Zombie","Zombie"),
            List.of("Skeleton","Skeleton","Zombie","Zombie"),
            List.of("Spider","Spider","Husk","Husk","Zombie"),
            List.of("Zombie","Skeleton","Skeleton"));
    private static final String PREFIX="§5§lNEXORA §r§8» §r";
    private NexoraPlugin foundation;private PvpPlugin pvp;private ChestUI ui;
    private DungeonRepository repo;private ArenaWorld arena;private boolean active;
    private final Map<UUID,Run> runs=new HashMap<>();
    private final Map<Long,Run> mobRuns=new HashMap<>();
    private final Map<UUID,Stored> recovery=new HashMap<>();
    private final Set<UUID> recovering=new HashSet<>(),starting=new HashSet<>();
    private final Map<UUID,Position> internalTeleport=new HashMap<>();
    private final Map<Integer,UUID> reserved=new HashMap<>();
    private final Map<UUID,Long> requests=new HashMap<>();
    private long serial;private int maintenance;
    private final List<CompletableFuture<?>> pendingWrites=new ArrayList<>();

    static final class Run {
        final Stored data;final int slot;final Map<Long,Entity> mobs=new LinkedHashMap<>();
        int wave;long nextWave,shockAt,shockBlast,finishAt;Vector3 danger;Entity boss;
        boolean confirmed,finishing,closed;
        Run(Stored data,int slot){this.data=data;this.slot=slot;}
    }
    @Override public void onEnable(){
        foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        try{
            repo=new DungeonRepository(foundation.gameplayDatabase());
            repo.initialize().get(15,TimeUnit.SECONDS);repo.prune().get(10,TimeUnit.SECONDS);
        }catch(Exception e){getLogger().error("Dungeon database initialization failed",e);getServer().getPluginManager().disablePlugin(this);return;}
        arena=new ArenaWorld(this);arena.open();active=true;
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,this::tick,10);
        getLogger().info("NEXORA Dungeons: "+arena.status());
    }
    private void msg(Player p,String s){p.sendMessage(PREFIX+s);}
    private void main(Runnable action){if(active)try{getServer().getScheduler().scheduleTask(this,action);}catch(RuntimeException ignored){}}
    private void write(CompletableFuture<?> future){
        pendingWrites.add(future);future.exceptionally(e->{getLogger().error("Dungeon database action failed",e);return null;});
    }
    private boolean safeOrigin(Player p){
        if(arena.managed(p)||!p.isSurvival()||!p.isAlive()||!p.isOnGround()||pvp.inCombat(p))return false;
        int x=p.getFloorX(),y=p.getFloorY(),z=p.getFloorZ();Level l=p.getLevel();
        return l!=null&&l.isChunkLoaded(x>>4,z>>4)&&l.getBlock(x,y-1,z).isSolid()
            &&l.getBlock(x,y,z).isAir()&&l.getBlock(x,y+1,z).isAir();
    }
    private Origin origin(Player p){return new Origin(p.getLevel().getFolderName(),p.x,p.y,p.z,(float)p.yaw,(float)p.pitch);}
    private Position safeReturn(Stored record){
        if(record!=null){
            Origin o=record.origin();Level l=getServer().getLevelByName(o.level());
            if(l!=null&&!arena.managed(l)){
                int x=(int)Math.floor(o.x()),y=(int)Math.floor(o.y()),z=(int)Math.floor(o.z());
                if(l.loadChunk(x>>4,z>>4,false)&&l.getBlock(x,y-1,z).isSolid()&&l.getBlock(x,y,z).isAir()&&l.getBlock(x,y+1,z).isAir())
                    return new Location(o.x(),o.y(),o.z(),o.yaw(),o.pitch(),l);
            }
        }
        Level normal=getServer().getDefaultLevel();
        return normal!=null&&!arena.managed(normal)?normal.getSafeSpawn():null;
    }
    private boolean teleport(Player p,Position pos){
        if(pos==null||pos.getLevel()==null||!p.isOnline())return false;
        UUID id=p.getUniqueId();internalTeleport.put(id,pos);
        try{return p.teleport(pos,PlayerTeleportEvent.TeleportCause.PLUGIN)&&p.getLevel()==pos.getLevel()&&p.distanceSquared(pos)<4;}
        finally{internalTeleport.remove(id);}
    }
    private int freeSlot(){
        for(int i=0;i<COUNT;i++){
            if(reserved.containsKey(i))continue;boolean occupied=false;
            for(Run run:runs.values())if(run.slot==i){occupied=true;break;}
            if(!occupied)return i;
        }
        return -1;
    }

    private void start(Player p){
        UUID id=p.getUniqueId();
        if(!active||!arena.ready()){msg(p,"§cКрипта ещё строится.");return;}
        if(runs.containsKey(id)||!starting.add(id)){msg(p,"§eТы уже начинаешь испытание.");return;}
        if(recovery.containsKey(id)||!safeOrigin(p)){
            starting.remove(id);msg(p,"§cВстань на безопасное место в выживании и выйди из PvP.");return;
        }
        int slot=freeSlot();
        if(slot<0){starting.remove(id);msg(p,"§eВсе четыре арены заняты.");return;}
        reserved.put(slot,id);Origin from=origin(p);
        var future=repo.begin(id,from,TIMEOUT);write(future);
        future.whenComplete((begin,error)->main(()->{
            Player q=getServer().getPlayer(id).orElse(null);
            if(error!=null){reserved.remove(slot,id);starting.remove(id);if(q!=null)msg(q,"§cНе удалось начать испытание.");return;}
            if(begin.result()!=Result.OK){
                reserved.remove(slot,id);starting.remove(id);
                if(begin.result()==Result.ACTIVE){
                    if(q!=null){recovery.put(id,begin.run());recoverPlayer(q,begin.run());}
                }else if(q!=null)msg(q,begin.result()==Result.LIMIT?"§eДневные награды исчерпаны.":"§eКрипта ещё на перезарядке.");
                return;
            }
            Stored data=begin.run();
            // The reservation commits asynchronously. Never teleport a player who moved, disconnected or entered combat meanwhile.
            if(q!=p||!safeOrigin(q)||!q.getLevel().getFolderName().equals(from.level())||q.distanceSquared(new Vector3(from.x(),from.y(),from.z()))>2){
                reserved.remove(slot,id);starting.remove(id);write(repo.returned(id,data.token()));if(q!=null)msg(q,"§eВход отменён: ты переместился или вступил в бой.");return;
            }
            Run run=new Run(data,slot);runs.put(id,run);
            if(!teleport(q,arena.entry(slot))){
                runs.remove(id);reserved.remove(slot,id);starting.remove(id);
                if(arena.managed(q)){recovery.put(id,data);recoverPlayer(q,data);}else write(repo.returned(id,data.token()));
                msg(q,"§cНе удалось войти.");return;
            }
            var confirmed=repo.confirm(id,data.token());write(confirmed);
            confirmed.whenComplete((result,failure)->main(()->{
                reserved.remove(slot,id);starting.remove(id);
                if(runs.get(id)!=run||run.closed)return;
                Player player=getServer().getPlayer(id).orElse(null);
                if(failure!=null||result!=Result.OK||player==null||!arena.managed(player)){
                    abort(run,"§cИспытание не началось.",true);return;
                }
                run.confirmed=true;run.nextWave=repo.now()+3;
                msg(player,"§dКрипта Пустоты §8| §f4 волны, 10 минут. §7Используй своё снаряжение.");
                player.sendTitle("§5КРИПТА ПУСТОТЫ","§fПервая волна через 3 секунды",5,40,5);
            }));
        }));
    }

    private Entity spawn(Run run,String type,Spot spot,boolean boss){
        Position pos=arena.mobSpot(run.slot,spot);
        Entity mob=Entity.createEntity(type,pos);
        if(mob==null||!mob.isAlive()||mob.closed)throw new IllegalStateException("Cannot create "+type);
        if(mob instanceof BaseEntity base)base.setPersistent(true);
        mob.namedTag.putString(MOB_TAG,run.data.token());
        // Scripted mobs are never real resource drops, and never registered as natural hunt targets.
        mob.namedTag.remove("nx_hunt_natural");
        if(boss){
            mob.setMaxHealth(80);mob.setHealth(80);
            mob.setNameTag("§5§l✦ СТРАЖ ПУСТОТЫ");mob.setNameTagVisible(true);mob.setNameTagAlwaysVisible(true);
            run.boss=mob;run.shockAt=repo.now()+8;
        }else{
            mob.setNameTag("§7Крипта §8• §d"+(type.equals("Skeleton")?"Стрелок":type.equals("Spider")?"Паук":type.equals("Husk")?"Пустынник":"Страж"));
            mob.setNameTagVisible(true);
        }
        run.mobs.put(mob.getId(),mob);mobRuns.put(mob.getId(),run);mob.spawnToAll();return mob;
    }
    private void nextWave(Run run,Player p){
        if(run.wave>=WAVES.size()){win(run);return;}
        List<String> wave=WAVES.get(run.wave++);run.nextWave=0;
        try{
            for(int i=0;i<wave.size();i++)spawn(run,wave.get(i),MOBS.get(i),run.wave==WAVES.size()&&i==0);
            p.sendTitle("§dВОЛНА "+run.wave+"/"+WAVES.size(),run.wave==WAVES.size()?"§5Страж Пустоты":"§fПобеди всех врагов",5,35,5);
        }catch(RuntimeException e){getLogger().error("Dungeon mob spawn failed",e);abort(run,"§cВолна не загрузилась; награда не выдана.",true);}
    }
    private void shock(Run run,Player p,long now){
        if(run.boss==null||!run.boss.isAlive()||run.boss.closed)return;
        if(run.danger==null&&now>=run.shockAt){
            run.danger=new Vector3(p.x,FLOOR+1.12,p.z);run.shockBlast=now+3;
            p.sendTitle("§cУДАР ПУСТОТЫ","§fВыйди из красного круга!",0,35,5);
        }
        if(run.danger!=null){
            boolean blast=now>=run.shockBlast;
            for(int i=0;i<24;i++){
                double angle=i*Math.PI/12;Vector3 pos=run.danger.add(Math.cos(angle)*3.5,0,Math.sin(angle)*3.5);
                arena.level().addParticle(new DustParticle(pos,blast?220:255,blast?50:20,blast?255:35),p);
            }
            if(blast){
                double dx=p.x-run.danger.x,dz=p.z-run.danger.z;
                if(dx*dx+dz*dz<=3.5*3.5)p.attack(new EntityDamageEvent(p,EntityDamageEvent.DamageCause.MAGIC,5));
                run.danger=null;run.shockAt=now+9;
            }
        }
    }

    private void tick(){
        if(!active)return;
        pendingWrites.removeIf(CompletableFuture::isDone);
        long now=repo.now();maintenance++;
        for(Run run:List.copyOf(runs.values())){
            UUID id=run.data.player();Player p=getServer().getPlayer(id).orElse(null);
            if(p==null||!p.isOnline()){abort(run,null,false);continue;}
            if(!p.isAlive())continue; // death listener arranges safe respawn
            if(!p.isSurvival()||!arena.managed(p)||!inside(run.slot,p.x,p.y,p.z)){abort(run,"§cТы покинул арену.",true);continue;}
            if(run.finishing){if(now-run.finishAt>20)abort(run,"§eБаза отвечает медленно. Возвращаем тебя; проверь баланс позже.",true);continue;}
            if(!run.confirmed){if(now>=run.data.deadline())abort(run,"§cВремя вышло.",true);continue;}
            if(now>=run.data.deadline()){abort(run,"§cВремя вышло.",true);continue;}
            boolean unexpected=false;
            for(Entity m:run.mobs.values()){
                if(m.closed||!m.isAlive()||!arena.managed(m)||!inside(run.slot,m.x,m.y,m.z)){unexpected=true;break;}
            }
            if(unexpected){abort(run,"§cВраг покинул арену. Испытание отменено.",true);continue;}
            if(run.mobs.isEmpty()&&now>=run.nextWave)nextWave(run,p);
            if(!run.closed&&!run.finishing){shock(run,p,now);p.sendPopup("§5КРИПТА §8| §f"+run.wave+"/4 §8| §cВрагов "+run.mobs.size()+" §8| §f"+Math.max(0,run.data.deadline()-now)+"с");}
        }
        if(maintenance%4==0){
            for(var item:List.copyOf(recovery.entrySet())){
                Player p=getServer().getPlayer(item.getKey()).orElse(null);
                if(p!=null&&p.isAlive()&&p.isOnline())recoverPlayer(p,item.getValue());
            }
            if(arena.level()!=null&&arena.managed(arena.level())){
                for(Entity e:arena.level().getEntities())if(e instanceof EntityLiving&&!(e instanceof Player)&&!mobRuns.containsKey(e.getId())&&!e.closed)e.close();
                for(Player p:arena.level().getPlayers().values()){
                    UUID id=p.getUniqueId();
                    if(!runs.containsKey(id)&&!recovery.containsKey(id)&&!recovering.contains(id)&&!starting.contains(id)&&p.isAlive())recoverLookup(p);
                }
            }
        }
        if(maintenance%240==0)write(repo.prune());
    }
    private void closeMobs(Run run){
        for(Entity e:run.mobs.values()){mobRuns.remove(e.getId());if(!e.closed)e.close();}
        run.mobs.clear();run.boss=null;run.danger=null;
    }
    private void detach(Run run){
        run.closed=true;UUID id=run.data.player();runs.remove(id,run);reserved.remove(run.slot,id);starting.remove(id);closeMobs(run);
        recovery.put(id,run.data);
    }
    private void abort(Run run,String text,boolean immediate){
        if(run.closed)return;
        detach(run);Player p=getServer().getPlayer(run.data.player()).orElse(null);
        if(p!=null&&text!=null)msg(p,text);
        if(immediate&&p!=null&&p.isAlive())recoverPlayer(p,run.data);
    }
    private void win(Run run){
        if(run.closed||run.finishing)return;run.finishing=true;run.finishAt=repo.now();closeMobs(run);
        award(run,0);
    }
    private void award(Run run,int retry){
        if(run.closed)return;
        var future=repo.reward(run.data.player(),run.data.token(),run.finishAt);write(future);
        future.whenComplete((result,error)->main(()->{
            if(run.closed)return;
            if(error!=null&&retry==0){getServer().getScheduler().scheduleDelayedTask(this,()->award(run,1),20);return;}
            Player p=getServer().getPlayer(run.data.player()).orElse(null);
            boolean paid=error==null&&(result==Result.OK||result==Result.ALREADY);
            detach(run);
            if(p!=null){
                if(paid){foundation.refreshPlayerHud(p);p.sendTitle("§a§lПОБЕДА!","§fСтраж Пустоты повержен",5,50,5);msg(p,"§aКрипта пройдена: §6+"+MONEY+" монет §b+"+COINS+" NXCoins §e+"+KEYS+" ключ.");}
                else msg(p,"§cНаграда не выдана: лимит или ошибка базы.");
                if(p.isAlive())recoverPlayer(p,run.data);
            }
        }));
    }

    private void recoverLookup(Player p){
        UUID id=p.getUniqueId();if(runs.containsKey(id)||starting.contains(id)||!recovering.add(id))return;
        repo.read(id).whenComplete((profile,error)->main(()->{
            recovering.remove(id);Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){getLogger().error("Could not load dungeon return",error);return;}
            if(runs.containsKey(id)||starting.contains(id))return;
            Stored saved=profile.recovery();
            if(saved!=null){
                recovery.put(id,saved);
                if(saved.state().equals("won"))msg(q,"§aНаграда завершённой крипты уже зачислена.");
                recoverPlayer(q,saved);
            }else if(arena.managed(q)&&q.isAlive())teleport(q,safeReturn(null));
        }));
    }
    private void recoverPlayer(Player p,Stored data){
        if(!p.isAlive()||!p.isOnline()||runs.containsKey(p.getUniqueId()))return;
        UUID id=p.getUniqueId();if(!recovering.add(id))return;
        if(arena.managed(p)&&!teleport(p,safeReturn(data))){recovering.remove(id);return;}
        if(arena.managed(p)){recovering.remove(id);return;}
        var clear=repo.returned(id,data.token());write(clear);
        clear.whenComplete((ok,error)->main(()->{
            recovering.remove(id);
            if(error==null)recovery.remove(id,data);
        }));
    }
    @EventHandler public void join(PlayerJoinEvent e){
        Player p=e.getPlayer();getServer().getScheduler().scheduleDelayedTask(this,()->{if(p.isOnline())recoverLookup(p);},10);
    }
    @EventHandler public void quit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();Run run=runs.get(id);
        if(run!=null)abort(run,null,false);
        recovery.remove(id);recovering.remove(id);requests.remove(id);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void death(PlayerDeathEvent e){
        Player p=e.getEntity();if(!arena.managed(p))return;
        e.setKeepInventory(true);e.setKeepExperience(true);e.setDrops(Item.EMPTY_ARRAY);e.setExperience(0);
        Run run=runs.get(p.getUniqueId());if(run!=null)abort(run,"§cИспытание проиграно. Снаряжение сохранено.",false);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void respawn(PlayerRespawnEvent e){
        UUID id=e.getPlayer().getUniqueId();Stored data=recovery.get(id);
        if(data==null&&!arena.managed(e.getPlayer())&&!arena.managed(e.getRespawnPosition()))return;
        // The first login can occur before asynchronous recovery lookup; keep a safe dungeon entry
        // temporarily so the durable return origin can be restored after join instead of lost.
        Position target=data==null&&e.isFirstSpawn()&&arena.managed(e.getPlayer())&&arena.ready()?arena.entry(0):safeReturn(data);
        if(target!=null)e.setRespawnPosition(target);
        getServer().getScheduler().scheduleDelayedTask(this,()->{
            Player p=e.getPlayer();if(!p.isOnline())return;
            if(data!=null)recoverPlayer(p,data);else recoverLookup(p);
        },10);
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void mobDeath(EntityDeathEvent e){
        Entity mob=e.getEntity();if(!arena.managed(mob)||mob instanceof Player)return;
        e.setDrops(Item.EMPTY_ARRAY);
        Run run=mobRuns.remove(mob.getId());
        if(run==null||run.closed)return;
        run.mobs.remove(mob.getId());
        Player killer=mob.getLastDamageCause() instanceof EntityDamageByEntityEvent d?attacker(d.getDamager()):null;
        if(killer==null||!killer.getUniqueId().equals(run.data.player())){
            abort(run,"§cВраг погиб не от твоего удара. Испытание отменено.",true);return;
        }
        if(mob==run.boss){run.boss=null;run.danger=null;}
        if(run.mobs.isEmpty())run.nextWave=run.wave>=WAVES.size()?repo.now():repo.now()+3;
    }
    private Player attacker(Entity e){
        return e instanceof Player p?p:e instanceof EntityProjectile shot&&shot.shootingEntity instanceof Player p?p:null;
    }
    private Entity source(Entity e){
        return e instanceof EntityProjectile shot&&shot.shootingEntity!=null?shot.shootingEntity:e;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void damage(EntityDamageEvent e){
        Entity victim=e.getEntity();if(!arena.managed(victim))return;
        Run mobRun=mobRuns.get(victim.getId());
        if(mobRun!=null){
            Player p=e instanceof EntityDamageByEntityEvent d?attacker(d.getDamager()):null;
            if(p==null||!p.getUniqueId().equals(mobRun.data.player())||mobRun.finishing||!mobRun.confirmed||!arena.managed(p)||!inside(mobRun.slot,p.x,p.y,p.z))e.setCancelled(true);
            return;
        }
        if(!(victim instanceof Player p)){e.setCancelled(true);return;}
        Run run=runs.get(p.getUniqueId());
        if(run==null||!run.confirmed||run.finishing){e.setCancelled(true);return;}
        if(e instanceof EntityDamageByEntityEvent d&&mobRuns.get(source(d.getDamager()).getId())!=run)e.setCancelled(true);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void teleportEvent(PlayerTeleportEvent e){
        if(!arena.managed(e.getFrom())&&!arena.managed(e.getTo()))return;
        Position permitted=internalTeleport.get(e.getPlayer().getUniqueId());
        if(permitted!=null&&e.getTo().getLevel()==permitted.getLevel()&&e.getTo().distanceSquared(permitted)<1)return;
        e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void move(PlayerMoveEvent e){
        if(!arena.managed(e.getFrom())&&!arena.managed(e.getTo()))return;
        Run run=runs.get(e.getPlayer().getUniqueId());
        if(run==null||!arena.managed(e.getTo())||!inside(run.slot,e.getTo().x,e.getTo().y,e.getTo().z))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void commands(PlayerCommandPreprocessEvent e){
        if(!arena.managed(e.getPlayer()))return;
        String[] parts=e.getMessage().strip().split("\\s+");String command=parts[0].replaceFirst("^/","").toLowerCase(Locale.ROOT);
        if(command.contains(":"))command=command.substring(command.lastIndexOf(':')+1);
        if(Set.of("dungeon","dungeons","crypt","msg","reply","r","tell","report").contains(command))return;
        e.setCancelled(true);msg(e.getPlayer(),"§cВ крипте команды отключены. §f/dungeon leave");
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void place(BlockPlaceEvent e){if(arena.managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e){if(arena.managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void ignite(BlockIgniteEvent e){if(arena.managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void blockExplosion(BlockExplodeEvent e){if(arena.managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void explosion(EntityExplodeEvent e){if(arena.managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void bucketFill(PlayerBucketFillEvent e){if(arena.managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void bucketEmpty(PlayerBucketEmptyEvent e){if(arena.managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e){if(arena.managed(e.getPlayer())&&e.getAction()==PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK&&!e.getBlock().isAir())e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void drop(PlayerDropItemEvent e){if(arena.managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void pickup(InventoryPickupItemEvent e){if(arena.managed(e.getItem()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void gamemode(PlayerGameModeChangeEvent e){if(arena.managed(e.getPlayer()))e.setCancelled(true);}

    private void leave(Player p){
        Run run=runs.get(p.getUniqueId());
        if(run!=null){if(run.finishing){msg(p,"§eНаграда оформляется.");return;}abort(run,"§eТы покинул испытание.",true);}
        else if(arena.managed(p))recoverLookup(p);
        else msg(p,"§7Ты не в крипте.");
    }
    private void menu(Player p,boolean text){
        UUID id=p.getUniqueId();long ticket=++serial;requests.put(id,ticket);
        repo.read(id).whenComplete((profile,error)->main(()->{
            if(!Objects.equals(requests.get(id),ticket))return;
            Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){msg(q,"§cНе удалось загрузить крипту.");return;}
            Run r=runs.get(id);
            long wait=Math.max(0,profile.cooldownUntil()-repo.now());
            String info="§7Побед: §f"+profile.wins()+" §8| §7Попыток: §f"+profile.attempts()+" §8| §7Сегодня: §f"+profile.dailyWins()+"/"+DAILY_LIMIT;
            if(text){msg(q,"§dКрипта Пустоты §7— 4 волны, 10 минут, собственное снаряжение.");
                q.sendMessage(info);q.sendMessage("§7Награда: §6"+MONEY+" монет §b"+COINS+" NXCoins §e"+KEYS+" ключ.");
                q.sendMessage(r!=null?"§cВолна "+r.wave+"/4, врагов: "+r.mobs.size():"§7Перезарядка: "+wait+"с. §f/dungeon start");
                return;
            }
            List<ChestUI.Button> b=new ArrayList<>();
            b.add(new ChestUI.Button(4,399,"§5Крипта Пустоты",x->menu(x,false),"§74 волны • 10 минут • соло",info));
            b.add(new ChestUI.Button(20,276,r==null?"§aВойти":"§eИспытание идёт",r2->{if(r==null)start(r2);else menu(r2,true);},
                    "§7Собственное снаряжение; сохраняется при смерти.","§6+"+MONEY+" монет §b+"+COINS+" NXCoins §e+"+KEYS+" ключ",wait>0?"§7Перезарядка "+wait+"с":arena.ready()?"§aКрипта готова":"§cМир не готов"));
            b.add(new ChestUI.Button(22,347,"§bПрофиль",x->menu(x,true),info,"§72 победы в сутки UTC"));
            b.add(new ChestUI.Button(24,166,"§cВыход",this::leave,"§7Выход завершит текущую попытку"));
            if(r==null)b.add(new ChestUI.Button(45,262,"§7Главное меню",x->getServer().dispatchCommand(x,"menu")));
            ui.open(q,"§5✦ NEXORA • КРИПТА",b);
        }));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(args.length==2&&args[0].equalsIgnoreCase("build")&&args[1].equals("CONFIRM")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage("Только консоль.");return true;}
            arena.build(sender);return true;
        }
        if(!(sender instanceof Player p)){sender.sendMessage("NEXORA Dungeon: "+arena.status()+". dungeon build CONFIRM");return true;}
        if(args.length==0){menu(p,false);return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "start"->start(p);
            case "leave"->leave(p);
            case "status","list"->menu(p,true);
            default->msg(p,"§7/dungeon [start|status|leave]");
        }return true;
    }
    @Override public void onDisable(){
        if(!active)return;
        // Don't await callbacks on main thread; recovery rows survive forced shutdown.
        for(Run run:List.copyOf(runs.values())){
            detach(run);Player p=getServer().getPlayer(run.data.player()).orElse(null);
            if(p!=null&&p.isAlive()&&(!arena.managed(p)||teleport(p,safeReturn(run.data))))write(repo.returned(run.data.player(),run.data.token()));
        }
        try{CompletableFuture.allOf(pendingWrites.toArray(CompletableFuture<?>[]::new)).get(10,TimeUnit.SECONDS);}
        catch(Exception e){getLogger().error("Dungeon storage shutdown incomplete; recovery retained",e);}
        active=false;runs.clear();mobRuns.clear();recovery.clear();reserved.clear();
    }
}
