package ru.nexora.gameplay.arenaevents;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.command.*;
import cn.nukkit.event.level.LevelUnloadEvent;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.inventory.InventoryPickupItemEvent;
import cn.nukkit.event.player.*;
import cn.nukkit.level.*;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static ru.nexora.gameplay.arenaevents.RoundState.*;

public final class ArenaEventsPlugin extends PluginBase implements Listener {
    private static final String PREFIX="§5NEXORA §8» §r";
    private final Set<UUID> internalTeleport=new HashSet<>();
    private final Map<UUID,Long> punches=new HashMap<>(), returnRetries=new HashMap<>();
    private final Set<CompletableFuture<?>> payouts=ConcurrentHashMap.newKeySet();
    private ArenaWorld arena;
    private RoundState round;
    private ReturnStore returns;
    private AwardRepository awards;
    private NexoraPlugin core;
    private PvpPlugin pvp;
    private ChestUI ui;
    private boolean available,auto;
    private int interval,lobbySec,roundSec,goal,minimum,mysticMinimum,maximum,dailyCap;
    private final long clockOrigin=System.nanoTime();
    private long next;
    private Mode nextMode=Mode.CAPTURE;
    private ArenaLayout.Pedestal mystic;

    @Override public void onEnable(){
        core=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        saveDefaultConfig();
        auto=getConfig().getBoolean("auto-start",true);
        interval=Math.clamp(getConfig().getInt("interval-minutes",45),5,240);
        lobbySec=Math.clamp(getConfig().getInt("registration-seconds",30),15,120);
        roundSec=Math.clamp(getConfig().getInt("round-seconds",120),30,300);
        goal=Math.clamp(getConfig().getInt("capture-seconds",20),10,Math.min(60,roundSec-5));
        minimum=Math.clamp(getConfig().getInt("min-players",2),2,12);
        mysticMinimum=Math.clamp(getConfig().getInt("mystic-min-players",1),1,12);
        maximum=Math.clamp(getConfig().getInt("max-players",24),Math.max(minimum,mysticMinimum),40);
        dailyCap=Math.clamp(getConfig().getInt("wins-per-day",3),1,5);
        next=now()+Math.clamp(getConfig().getInt("first-delay-minutes",10),1,interval)*60000L;
        getServer().getPluginManager().registerEvents(this,this);
        arena=new ArenaWorld(this);arena.load();
        try{
            returns=new ReturnStore(getDataFolder().toPath().resolve("returns.properties"));
            awards=new AwardRepository(core.gameplayDatabase());
            awards.initialize().get(15,TimeUnit.SECONDS);
            available=true;
        }catch(Exception e){getLogger().error("Arena storage unavailable; rounds disabled, protections remain",e);}
        getServer().getScheduler().scheduleRepeatingTask(this,this::tick,20);
        getLogger().info("NEXORA arena events: "+arena.status()+", rewards "+(available?"ready":"disabled"));
    }
    private long now(){return (System.nanoTime()-clockOrigin)/1000000L;}
    private int minPlayers(Mode m){return m==Mode.MYSTIC?mysticMinimum:minimum;}
    private void msg(CommandSender p,String s){p.sendMessage(PREFIX+s);}
    private boolean managed(Position p){return arena!=null&&arena.managed(p);}
    private boolean enrolled(Player p){return round!=null&&round.get(p.getUniqueId())!=null;}
    private boolean eligible(Player p){
        return p!=null&&p.isOnline()&&p.isAlive()&&p.isSurvival()&&!p.getAllowFlight()&&
            !p.isGliding()&&!p.isSwimming()&&p.getEffects().isEmpty()&&!pvp.inCombat(p);
    }
    private boolean teleport(Player p,Position pos){
        UUID id=p.getUniqueId();internalTeleport.add(id);
        try{return p.teleport(pos,PlayerTeleportEvent.TeleportCause.PLUGIN);}
        finally{internalTeleport.remove(id);}
    }
    private void forget(UUID id){
        if(returns==null)return;
        try{returns.forget(id);}catch(IOException e){getLogger().error("Could not clear arena return record",e);}
    }
    private void returnPlayer(Player p){
        if(!p.isOnline()||!p.isAlive())return;
        UUID id=p.getUniqueId();
        ReturnStore.Point point=returns==null?null:returns.get(id);
        boolean wasArena=managed(p)||point!=null&&p.getLevel()!=getServer().getDefaultLevel()&&p.getLevel().getFolderName().equals(ArenaWorld.WORLD);
        if(!wasArena){
            if(!p.getLevel().getFolderName().equals(ArenaWorld.WORLD))forget(id);
            return;
        }
        if(now()<returnRetries.getOrDefault(id,0L)||pvp.inCombat(p))return;
        Level target=point==null?null:getServer().getLevelByName(point.world());
        if(target==null||target==arena.level())target=getServer().getDefaultLevel();
        if(target==null||target==arena.level())return;
        Position destination=target.getSafeSpawn();
        if(point!=null&&target.getFolderName().equals(point.world())){
            // Return to the recorded location if safe; otherwise the level's safe point.
            Position safe=target.getSafeSpawn(new Vector3(point.x(),point.y(),point.z()));
            if(safe!=null)destination=new Location(safe.x,safe.y,safe.z,point.yaw(),point.pitch(),target);
        }
        if(teleport(p,destination)){returnRetries.remove(id);forget(id);msg(p,"§7Вы вернулись из арены.");}
        else{ returnRetries.put(id,now()+5000);msg(p,"§eВозврат временно недоступен. Повторим автоматически."); }
    }
    private void join(Player p){
        if(!available||!arena.ready()||round==null||round.phase()!=Phase.LOBBY||round.due(now())){
            msg(p,"§eРегистрация сейчас закрыта.");return;
        }
        if(enrolled(p)){msg(p,"§eВы уже участвуете.");return;}
        if(!eligible(p)||managed(p)){msg(p,"§cВход только в выживании, без боя, полёта и активных эффектов.");return;}
        Member m=round.enroll(p.getUniqueId(),p.getName(),now());
        if(m==null){msg(p,"§cМест нет или регистрация закрыта.");return;}
        try{
            // Record the return point before moving the player, so a reconnect/crash cannot strand them.
            returns.remember(p.getUniqueId(),new ReturnStore.Point(p.getLevel().getFolderName(),p.x,p.y,p.z,(float)p.yaw,(float)p.pitch));
        }catch(IOException|RuntimeException e){
            round.remove(p.getUniqueId());getLogger().error("Cannot persist return point",e);
            msg(p,"§cНе удалось сохранить точку возврата. Телепортация отменена.");return;
        }
        if(!teleport(p,arena.spawn(m.slot()))){
            round.remove(p.getUniqueId());forget(p.getUniqueId());msg(p,"§cТелепортация отменена.");return;
        }
        msg(p,"§aВы зарегистрированы. §7Начало через "+round.remaining(now())+" сек. /arenaevent leave");
    }
    private void leave(Player p){
        if(round!=null)round.remove(p.getUniqueId());
        if(managed(p))returnPlayer(p);
        else{forget(p.getUniqueId());msg(p,"§7Вы не на арене.");}
    }
    private void start(Mode mode){
        if(!available||!arena.ready()||round!=null)return;
        arena.capturePvp(false);arena.clearMystic();mystic=null;punches.clear();
        round=new RoundState(mode,now(),lobbySec,roundSec,goal,minPlayers(mode),maximum);
        getServer().broadcastMessage(PREFIX+"§d"+mode.title+"! §fРегистрация "+lobbySec+" сек. Приз §6"+mode.money+" монет §f+ §d"+mode.keys+" ключ."+(mode==Mode.MYSTIC?" §7Соло: 60 монет, 1 раз/день, без ключа.":"")+" /arenaevent");
        getLogger().info("Arena registration opened: "+mode+" "+round.id);
    }
    private void prune(){
        if(round==null)return;
        for(Member m:round.members()){
            Player p=getServer().getPlayer(m.id()).orElse(null);
            if(!eligible(p)||!managed(p)){
                round.remove(m.id());
                if(p!=null&&p.isOnline()){
                    if(managed(p))returnPlayer(p);else forget(m.id());
                }
            }
        }
    }
    private void begin(){
        if(!round.activate(now())){
            finish(round.cancel("Недостаточно участников"));return;
        }
        for(Member m:round.members()){
            Player p=getServer().getPlayer(m.id()).orElse(null);
            if(p==null||!teleport(p,arena.spawn(m.slot())))round.remove(m.id());
        }
        if(round.size()<round.minimum){finish(round.cancel("Недостаточно участников"));return;}
        if(round.mode==Mode.CAPTURE){
            // PVP is enabled only to receive attack packets. The listener always cancels damage;
            // it applies bounded minigame knockback without touching inventories/health.
            arena.capturePvp(true);
            getServer().broadcastMessage(PREFIX+"§dЗахват начался! §fУдерживайте центральный кристалл в одиночку "+goal+" сек. Удары только отталкивают.");
        }else{
            arena.capturePvp(false);
            mystic=arena.placeMystic();
            if(mystic==null){finish(round.cancel("Не удалось безопасно поставить сундук"));return;}
            for(Member m:round.members())getServer().getPlayer(m.id()).ifPresent(p->msg(p,"§dМистический сундук появился! §fНайди его на одном из восьми золотых пьедесталов."));
        }
        getLogger().info("Arena round active: "+round.mode+" participants="+round.size());
    }
    private void tick(){
        long t=now();
        punches.values().removeIf(until->until<t);returnRetries.values().removeIf(until->until<t);
        if(arena.level()!=null){
            for(Player p:new ArrayList<>(arena.level().getPlayers().values())){
                if(!enrolled(p)){returnPlayer(p);continue;}
                if(arena.outside(p))teleport(p,arena.spawn(round.get(p.getUniqueId()).slot()));
            }
        }
        prune();
        if(round==null){
            if(auto&&available&&arena.ready()&&t>=next){
                int online=getServer().getOnlinePlayers().size();Mode mode=nextMode;
                if(mode==Mode.CAPTURE&&online<minimum&&online>=mysticMinimum)mode=Mode.MYSTIC;
                if(online>=minPlayers(mode)){nextMode=mode==Mode.CAPTURE?Mode.MYSTIC:Mode.CAPTURE;start(mode);}
            }
            return;
        }
        if(round.phase()==Phase.LOBBY){
            if(round.due(t)){begin();return;}
            for(Member m:round.members())getServer().getPlayer(m.id()).ifPresent(p->p.sendActionBar("§dИвент §f"+round.remaining(t)+" сек. §8| §bУчастников "+round.size()+"/"+round.minimum+"+"));
            return;
        }
        Set<UUID> touching=new HashSet<>();
        if(round.mode==Mode.CAPTURE){
            for(Member m:round.members())getServer().getPlayer(m.id()).ifPresent(p->{if(arena.inCapture(p))touching.add(m.id());});
        }
        Outcome result=round.tick(t,touching);
        if(result!=null){finish(result);return;}
        if(round.mode==Mode.MYSTIC&&mystic==null){finish(round.cancel("Сундук недоступен"));return;}
        for(Member m:round.members())getServer().getPlayer(m.id()).ifPresent(p->{
            if(round.mode==Mode.CAPTURE){
                String point=touching.size()>1?"§cОспаривается":touching.contains(m.id())?"§aУдерживаешь":"§7Зайди в кольцо";
                p.sendActionBar(point+" §8| §d"+m.score()+"/"+goal+" §8| §f"+round.remaining(t)+" сек.");
            }else{
                double dx=p.x-(mystic.x()+.5),dz=p.z-(mystic.z()+.5),distance=Math.sqrt(dx*dx+dz*dz);
                p.sendActionBar("§dСундук: §f"+(distance<9?"горячо":distance<22?"тепло":"холодно")+" §8| §f"+round.remaining(t)+" сек.");
            }
        });
    }
    private void finish(Outcome result){
        if(round==null||result==null)return;
        RoundState finished=round;round=null;next=now()+interval*60000L;
        arena.capturePvp(false);arena.clearMystic();mystic=null;punches.clear();
        if(arena.level()!=null)for(Player p:new ArrayList<>(arena.level().getPlayers().values()))returnPlayer(p);
        getServer().broadcastMessage(PREFIX+"§d"+finished.mode.title+": §f"+result.reason()+".");
        if(result.winner()==null||awards==null)return;
        UUID winner=result.winner();String name=result.name();Instant at=Instant.now();
        CompletableFuture<AwardRepository.Award> write=awards.award(finished.id,finished.mode,winner,at,dailyCap,result.solo());
        payouts.add(write);
        write.whenComplete((award,error)->{
            payouts.remove(write);
            if(error!=null)getLogger().error("Arena prize not committed: "+finished.id,error);
            try{getServer().getScheduler().scheduleTask(this,()->{
                if(error!=null){getServer().broadcastMessage(PREFIX+"§eПобедитель "+name+", награда не подтверждена.");return;}
                if(award.duplicate())return;
                if(award.limited()){getServer().broadcastMessage(PREFIX+"§aПобедитель: §f"+name+" §7(дневной лимит наград).");return;}
                getServer().broadcastMessage(PREFIX+"§aПобедитель: §f"+name+" §6+"+award.money()+" монет"+(award.keys()>0?" §d+"+award.keys()+" ключ":"")+"!");
                getServer().getPlayer(winner).ifPresent(core::refreshGameplayProfile);
            });}catch(RuntimeException ignored){}
        });
    }
    private void claim(Player p,Block block){
        if(round==null||round.mode!=Mode.MYSTIC||round.phase()!=Phase.ACTIVE||!enrolled(p)||!eligible(p)||
            !arena.chestAt(block)||p.distanceSquared(block)>25)return;
        prune();if(round==null)return;
        Outcome result=round.claim(p.getUniqueId(),now());if(result!=null)finish(result);
    }

    private void menu(Player p){
        List<ChestUI.Button> b=new ArrayList<>();
        if(round==null)b.add(new ChestUI.Button(4,347,"§7"+(arena.ready()?"Ивенты ожидают":"Арена ещё не готова"),null,
            "§7Следующее событие: §f"+(auto?Math.max(0,(next-now())/60000)+" мин.":"ручной запуск")));
        else{
            b.add(new ChestUI.Button(4,round.mode.icon,"§d"+round.mode.title,null,"§7Фаза: §f"+(round.phase()==Phase.LOBBY?"Регистрация":"Игра"),
                "§7Осталось: §f"+round.remaining(now())+" сек.","§7Участников: §b"+round.size(),"§7Приз: §6"+round.mode.money+" монет §d+"+round.mode.keys+" ключ"));
            if(round.phase()==Phase.LOBBY&&!enrolled(p))b.add(new ChestUI.Button(31,288,"§aУчаствовать",this::join,"§7Телепортация на отдельную арену"));
            if(enrolled(p)||managed(p))b.add(new ChestUI.Button(40,166,"§cПокинуть арену",this::leave,"§7Вернуться на прежнее место"));
            if(round.mode==Mode.CAPTURE&&round.phase()==Phase.ACTIVE){
                int i=0;for(Member m:round.leaders().stream().limit(5).toList()){
                    b.add(new ChestUI.Button(20+i++,266,"§6"+m.name(),null,"§7Очки: §f"+m.score()+"/"+goal));
                }
            }
        }
        b.add(new ChestUI.Button(11,399,"§dЗахват кристалла",null,"§7Удерживай центральное кольцо в одиночку.","§7Удары отталкивают без урона/потери вещей."));
        b.add(new ChestUI.Button(15,130,"§5Мистический сундук",null,"§7Найди появившийся сундук первым.","§7Соло: 60 монет, 1 раз в день, без ключа.","§7Коснись сундука, чтобы получить приз."));
        b.add(new ChestUI.Button(45,262,"§7Главное меню",q->getServer().dispatchCommand(q,"menu")));
        b.add(new ChestUI.Button(50,347,"§aОбновить",this::menu,"§7Дневной лимит побед: "+dailyCap));
        ui.open(p,"§5✦ NEXORA • АРЕНА ИВЕНТОВ",b);
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(command.getName().equals("arenaeventadmin")){
            if(!sender.hasPermission("nexora.arenaevent.admin"))return true;
            if(args.length==2&&args[0].equalsIgnoreCase("build")&&args[1].equals("CONFIRM")){
                if(!(sender instanceof ConsoleCommandSender)){msg(sender,"§cПостройка только из консоли.");return true;}
                arena.build(sender);return true;
            }
            if(args.length!=1)return false;
            switch(args[0].toLowerCase(Locale.ROOT)){
                case "capture","mystic" -> {
                    if(!available||!arena.ready()||round!=null){msg(sender,"§cАрена не готова либо событие уже идёт.");return true;}
                    start(args[0].equalsIgnoreCase("capture")?Mode.CAPTURE:Mode.MYSTIC);
                }
                case "stop" -> {if(round!=null)finish(round.cancel("Ивент остановлен без награды"));else msg(sender,"§7Нет активного ивента.");}
                case "status" -> msg(sender,"Арена "+arena.status()+", хранилище "+(available?"готово":"недоступно")+
                    ", событие "+(round==null?"нет":round.mode+" "+round.phase()+" "+round.size()+"/"+round.minimum+"+ игроков")+".");
                case "check" -> {
                    if(!(sender instanceof ConsoleCommandSender)||round!=null||!getServer().getOnlinePlayers().isEmpty()){
                        msg(sender,"§cДиагностика только из консоли на пустой свободной арене.");return true;
                    }
                    msg(sender,arena.diagnostic()?"§aФизический сундук: блок + сущность подтверждены, после проверки удалён.":"§cПроверка сундука не пройдена.");
                }
                default -> {return false;}
            }
            return true;
        }
        if(!(sender instanceof Player p)){msg(sender,"Арена "+arena.status()+". /arenaeventadmin status");return true;}
        if(args.length==0){menu(p);return true;}
        if(args.length==1&&args[0].equalsIgnoreCase("join")){join(p);return true;}
        if(args.length==1&&args[0].equalsIgnoreCase("leave")){leave(p);return true;}
        return false;
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void teleportEvent(PlayerTeleportEvent e){
        if(!managed(e.getFrom())&&!managed(e.getTo()))return;
        if(!internalTeleport.contains(e.getPlayer().getUniqueId())){e.setCancelled(true);msg(e.getPlayer(),"§cВход/выход только через /arenaevent.");}
    }
    @EventHandler public void joinRecovery(PlayerJoinEvent e){
        Player p=e.getPlayer();
        if(managed(p)||returns!=null&&returns.get(p.getUniqueId())!=null)
            getServer().getScheduler().scheduleDelayedTask(this,()->{if(p.isOnline()&&!enrolled(p))returnPlayer(p);},10);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void death(PlayerDeathEvent e){
        if(!managed(e.getEntity()))return;
        e.setKeepInventory(true);e.setKeepExperience(true);e.setDrops(new cn.nukkit.item.Item[0]);e.setExperience(0);
        if(round!=null)round.remove(e.getEntity().getUniqueId());
    }
    @EventHandler public void respawn(PlayerRespawnEvent e){
        Player p=e.getPlayer();
        if(managed(p)||returns!=null&&returns.get(p.getUniqueId())!=null)
            getServer().getScheduler().scheduleDelayedTask(this,()->{if(p.isOnline()&&!enrolled(p))returnPlayer(p);},10);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void unload(LevelUnloadEvent e){
        if(arena!=null&&arena.level()==e.getLevel())e.setCancelled(true);
    }
    @EventHandler public void quit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();if(round!=null)round.remove(id);punches.remove(id);returnRetries.remove(id);
        if(!managed(e.getPlayer()))forget(id);
    }
    @EventHandler(priority=EventPriority.NORMAL,ignoreCancelled=true) public void damage(EntityDamageEvent e){
        if(!managed(e.getEntity()))return;
        e.setCancelled(true);
        if(round==null||round.mode!=Mode.CAPTURE||round.phase()!=Phase.ACTIVE||
                e.getCause()!=EntityDamageEvent.DamageCause.ENTITY_ATTACK||
                !(e instanceof EntityDamageByEntityEvent d)||!(d.getDamager() instanceof Player attacker)||!(e.getEntity() instanceof Player victim)||
                attacker==victim||!managed(attacker)||!enrolled(attacker)||!enrolled(victim)||!eligible(attacker)||!eligible(victim)||
                attacker.distanceSquared(victim)>25)return;
        long t=now();UUID id=attacker.getUniqueId();
        if(t<punches.getOrDefault(id,0L))return;
        double dx=victim.x-attacker.x,dz=victim.z-attacker.z,length=Math.hypot(dx,dz);
        if(length<.1)return;
        punches.put(id,t+1200);
        victim.setMotion(new Vector3(dx/length*.52,.24,dz/length*.52));
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEvent e){
        if(!managed(e.getPlayer()))return;
        e.setCancelled(true);
        if(e.getAction()==PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK||e.getAction()==PlayerInteractEvent.Action.LEFT_CLICK_BLOCK)
            claim(e.getPlayer(),e.getBlock());
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){
        if(managed(e.getBlock())){e.setCancelled(true);claim(e.getPlayer(),e.getBlock());}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void place(BlockPlaceEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void gamemode(PlayerGameModeChangeEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void flying(PlayerToggleFlightEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void consume(PlayerItemConsumeEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void bucketFill(PlayerBucketFillEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void bucketEmpty(PlayerBucketEmptyEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void hunger(PlayerFoodLevelChangeEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void drop(PlayerDropItemEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void pickup(InventoryPickupItemEvent e){if(managed(e.getItem()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void portal(EntityPortalEnterEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void projectile(ProjectileLaunchEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void ignite(BlockIgniteEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void burn(BlockBurnEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void piston(BlockPistonEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void entityChange(EntityBlockChangeEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void explode(EntityExplodeEvent e){if(managed(e.getPosition()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void blockExplode(BlockExplodeEvent e){if(managed(e.getPosition()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void commands(PlayerCommandPreprocessEvent e){
        if(!managed(e.getPlayer()))return;
        String cmd=e.getMessage().strip().split("\\s+",2)[0].replaceFirst("^/","").toLowerCase(Locale.ROOT);
        if(cmd.contains(":"))cmd=cmd.substring(cmd.lastIndexOf(':')+1);
        if(!Set.of("arenaevent","msg","tell","w","r","reply","list","online").contains(cmd)){
            e.setCancelled(true);msg(e.getPlayer(),"§7Для выхода используйте /arenaevent leave.");
        }
    }
    @Override public void onDisable(){
        if(round!=null){round.cancel("Остановка сервера");round=null;}
        if(arena!=null){
            arena.capturePvp(false);arena.clearMystic();
            if(arena.level()!=null)for(Player p:new ArrayList<>(arena.level().getPlayers().values()))returnPlayer(p);
        }
        try{CompletableFuture.allOf(payouts.toArray(new CompletableFuture<?>[0])).get(5,TimeUnit.SECONDS);}
        catch(Exception e){getLogger().warning("Outstanding award transaction could not be confirmed before shutdown");}
        internalTeleport.clear();punches.clear();returnRetries.clear();
    }
}
