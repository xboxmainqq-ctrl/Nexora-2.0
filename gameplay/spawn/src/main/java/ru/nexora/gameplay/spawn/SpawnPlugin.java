package ru.nexora.gameplay.spawn;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.blockentity.BlockEntity;
import cn.nukkit.blockentity.BlockEntitySign;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.*;
import cn.nukkit.level.*;
import cn.nukkit.level.format.generic.BaseFullChunk;
import cn.nukkit.level.format.leveldb.LevelDBProvider;
import cn.nukkit.math.Vector3;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.utils.DyeColor;
import ru.nexora.gameplay.pvp.PvpPlugin;
import ru.nexora.nukkit.commands.SpawnData;
import ru.nexora.nukkit.commands.SpawnStorage;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class SpawnPlugin extends PluginBase implements Listener {
    public static final String WORLD="nexora_hub";
    private static final String PREFIX="§5NEXORA §8» §r";
    private static final String MARKER="nexora-hub-layout-v1";
    private final Map<UUID,Long> clicks=new HashMap<>();
    private Level hub;
    private HubLayout blueprint;
    private int progress;
    private final List<CompletableFuture<Void>> durableChunks=new ArrayList<>();
    private boolean ready, building;
    private PvpPlugin pvp;
    private Path worldPath, coreFolder;
    private SpawnStorage spawnStorage;
    private DecorationService decorating;
    private CaseKioskService caseKiosks;
    private VillageService village;
    private CaseWayfinding wayfinding;
    private static final SpawnData HUB_SPAWN=new SpawnData(WORLD,0.5,HubLayout.FLOOR+1,HubLayout.SPAWN_Z+0.5,180,0);
    private static final int LOW_CHUNK=(-HubLayout.R)>>4, HIGH_CHUNK=HubLayout.R>>4;
    private static final int WIDTH=HIGH_CHUNK-LOW_CHUNK+1, TOTAL=WIDTH*WIDTH;

    @Override public void onEnable(){
        worldPath=Path.of(getServer().getDataPath(),"worlds",WORLD);
        coreFolder=getServer().getPluginManager().getPlugin("NEXORA").getDataFolder().toPath();
        spawnStorage=new SpawnStorage(coreFolder);
        pvp=(PvpPlugin)getServer().getPluginManager().getPlugin("NEXORA_PvP");
        getServer().getPluginManager().registerEvents(this,this);
        if(Files.isRegularFile(worldPath.resolve(MARKER))){
            try{
                if(getServer().getLevelByName(WORLD)==null&&!getServer().loadLevel(WORLD))throw new IOException("Cannot load hub world");
                hub=getServer().getLevelByName(WORLD);
                if(hub==null||hub==getServer().getDefaultLevel())throw new IOException("Independent hub world required");
                blueprint=new HubLayout();
                validate();
                configureWorld();
                ready=true;
            }catch(RuntimeException|IOException e){getLogger().error("Hub not activated; saved world failed validation",e);}
        }
        getServer().getScheduler().scheduleRepeatingTask(this,()->{
            long now=System.currentTimeMillis();clicks.values().removeIf(t->t<=now);
            if(!ready||hub==null)return;
            for(Player p:hub.getPlayers().values()){
                if(outside(p)&&!p.isCreative()&&!p.isSpectator()){
                    p.teleport(destination(),PlayerTeleportEvent.TeleportCause.PLUGIN);
                }
            }
        },10);
        if(ready)initializeCases();
        getServer().getScheduler().scheduleRepeatingTask(this,()->{if(caseKiosks!=null)caseKiosks.tick();},4);
        getServer().getScheduler().scheduleRepeatingTask(this,()->{if(hub!=null&&!hub.getPlayers().isEmpty()&&caseKiosks!=null&&caseKiosks.installed()){if(wayfinding==null)wayfinding=new CaseWayfinding(hub);wayfinding.tick();}else if(wayfinding!=null)wayfinding.stop();},20);
        getLogger().info("NEXORA Hub: "+(ready?"ready":"not built; nexhub build CONFIRM"));
    }

    private boolean managed(Level level){return hub!=null&&hub==level&&hub!=getServer().getDefaultLevel();}
    private boolean managed(Position pos){return pos!=null&&managed(pos.getLevel());}
    private boolean outside(Position pos){return pos.y<HubLayout.FLOOR-3||pos.x*pos.x+pos.z*pos.z>73.5*73.5;}
    private Location destination(){return new Location(HUB_SPAWN.x(),HUB_SPAWN.y(),HUB_SPAWN.z(),HUB_SPAWN.yaw(),HUB_SPAWN.pitch(),hub);}
    private boolean active(){
        if(!ready)return false;
        try{return spawnStorage.load().map(d->d.world().equals(WORLD)).orElse(false);}
        catch(IOException e){return false;}
    }
    private void configureWorld(){
        hub.setSpawnLocation(destination());
        hub.setTime(5500);
        GameRules r=hub.getGameRules();
        for(GameRule rule:List.of(GameRule.PVP,GameRule.DO_DAYLIGHT_CYCLE,GameRule.DO_WEATHER_CYCLE,
                GameRule.DO_MOB_SPAWNING,GameRule.DO_MOB_LOOT,GameRule.DO_FIRE_TICK,GameRule.MOB_GRIEFING,
                GameRule.DO_TILE_DROPS,GameRule.TNT_EXPLODES,GameRule.RESPAWN_BLOCKS_EXPLODE,
                GameRule.PROJECTILES_CAN_BREAK_BLOCKS,GameRule.FALL_DAMAGE,GameRule.FIRE_DAMAGE,GameRule.DROWNING_DAMAGE))
            r.setGameRule(rule,false);
        r.setGameRule(GameRule.RANDOM_TICK_SPEED,0);
        r.setGameRule(GameRule.SPAWN_RADIUS,0);
    }
    private void validate() throws IOException{
        int sx=(int)Math.floor(HUB_SPAWN.x()),sz=(int)Math.floor(HUB_SPAWN.z());
        if(!hub.loadChunk(sx>>4,sz>>4,false)||
                hub.getBlock(sx,HubLayout.FLOOR,sz).getId()!=Block.SEA_LANTERN||
                !hub.getBlock(sx,HubLayout.FLOOR+1,sz).isAir()||
                !hub.getBlock(sx,HubLayout.FLOOR+2,sz).isAir())
            throw new IOException("Missing safe arrival platform");
        for(HubLayout.Sign sign:blueprint.signs()){
            if(!hub.loadChunk(sign.x()>>4,sign.z()>>4,false)||
                hub.getBlock(sign.x(),sign.y(),sign.z()).getId()!=Block.SIGN_POST)
                throw new IOException("Missing kiosk: "+sign.title());
            if(!(hub.getBlockEntity(new Vector3(sign.x(),sign.y(),sign.z())) instanceof BlockEntitySign))
                throw new IOException("Missing kiosk sign entity: "+sign.title());
        }
    }

    @Override public void onDisable(){if(wayfinding!=null)wayfinding.stop();}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(command.getName().equalsIgnoreCase("casewarp")||args.length==2&&args[0].equalsIgnoreCase("cases")&&args[1].equalsIgnoreCase("go")){
            if(sender instanceof Player p)caseWarp(p);else sender.sendMessage(PREFIX+"Только для игроков.");
            return true;
        }
        if(args.length==2&&args[0].equalsIgnoreCase("village")&&args[1].equalsIgnoreCase("plan")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage(PREFIX+"§cТолько из серверной консоли.");return true;}
            VillageService v=village(sender);if(v!=null)v.preview(sender);return true;
        }
        if(args.length==1&&args[0].equalsIgnoreCase("status")){
            if(sender instanceof Player p&&!p.isOp()){sender.sendMessage(PREFIX+"§cНедостаточно прав.");return true;}
            sender.sendMessage(PREFIX+"Мир "+(ready?"готов":building?"строится "+progress+"/"+TOTAL:"не готов")
                +", основной /spawn "+(active()?"перенесён в цитадель":"не изменён")+".");
            return true;
        }
        if(args.length==2&&args[0].equalsIgnoreCase("cases")&&args[1].equalsIgnoreCase("plan")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage(PREFIX+"§cТолько из серверной консоли.");return true;}
            CaseKioskService c=cases(sender);if(c!=null)c.preview(sender);return true;
        }
        if(args.length==2&&args[0].equalsIgnoreCase("decorate")&&args[1].equalsIgnoreCase("plan")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage(PREFIX+"§cТолько из серверной консоли.");return true;}
            DecorationService d=decoration(sender);if(d!=null)d.preview(sender);return true;
        }
        if(args.length==2&&args[1].equals("CONFIRM")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage(PREFIX+"§cТолько из серверной консоли.");return true;}
            switch(args[0].toLowerCase(Locale.ROOT)){
                case "build" -> startBuild(sender);
                case "activate" -> activate(sender);
                case "deactivate" -> deactivate(sender);
                case "decorate" -> {DecorationService d=decoration(sender);if(d!=null)d.apply(sender);}
                case "cases" -> {CaseKioskService c=cases(sender);if(c!=null)c.apply(sender);}
                case "village" -> {VillageService v=village(sender);if(v!=null)v.apply(sender);}
                default -> sender.sendMessage("nexhub build|activate|deactivate|decorate|cases CONFIRM | village plan | village CONFIRM");
            }
            return true;
        }
        if(!(sender instanceof Player p)){
            sender.sendMessage("nexhub status | build CONFIRM | activate CONFIRM | deactivate CONFIRM | decorate plan | decorate CONFIRM | cases plan | cases CONFIRM | village plan | village CONFIRM");
            return true;
        }
        if(args.length==1&&args[0].equalsIgnoreCase("exit")){
            if(!managed(p)){p.sendMessage(PREFIX+"§cВы и так не в цитадели.");return true;}
            exit(p);return true;
        }
        if(args.length!=0){p.sendMessage(PREFIX+"§7Используйте /nexhub или /nexhub exit.");return true;}
        enter(p);return true;
    }
    private void initializeCases(){
        if(caseKiosks==null&&ready&&hub!=null&&blueprint!=null){
            try{caseKiosks=new CaseKioskService(this,hub,worldPath,spawnStorage,pvp,blueprint);}
            catch(RuntimeException|LinkageError e){getLogger().error("Physical cases unavailable; existing hub unaffected",e);}
        }
    }
    private CaseKioskService cases(CommandSender sender){
        if(!ready||building||hub==null||blueprint==null){sender.sendMessage(PREFIX+"§cГотовая независимая цитадель не найдена; ничего не изменено.");return null;}
        if(decorating!=null&&decorating.busy()){sender.sendMessage(PREFIX+"§cДождитесь окончания декорирования.");return null;}
        initializeCases();
        if(caseKiosks==null)sender.sendMessage(PREFIX+"§cПлан кейсов недоступен.");
        return caseKiosks;
    }
    private DecorationService decoration(CommandSender sender){
        if(!ready||building||hub==null||blueprint==null){sender.sendMessage(PREFIX+"§cГотовая независимая цитадель не найдена; ничего не изменено.");return null;}
        try{
            if(decorating==null)decorating=new DecorationService(this,hub,worldPath,spawnStorage,blueprint);
            return decorating;
        }catch(RuntimeException e){getLogger().error("Invalid decoration layout",e);sender.sendMessage(PREFIX+"§cПлан декора не прошёл проверку.");return null;}
    }
    private VillageService village(CommandSender sender){
        if(!ready||building||hub==null||blueprint==null||caseKiosks==null||!caseKiosks.installed()||caseKiosks.busy()||
                decorating!=null&&decorating.busy()){
            sender.sendMessage(PREFIX+"§cСначала завершите установку хаба и трёх кейсов.");return null;
        }
        try{if(village==null)village=new VillageService(this,hub,worldPath,spawnStorage,blueprint);return village;}
        catch(RuntimeException e){getLogger().error("Invalid village layout",e);sender.sendMessage(PREFIX+"§cПлан деревни недоступен.");return null;}
    }
    private void caseWarp(Player p){
        if(pvp.inCombat(p)){p.sendMessage(PREFIX+"§cНельзя телепортироваться в бою.");return;}
        if(!ready||hub==null||caseKiosks==null||!caseKiosks.installed()){p.sendMessage(PREFIX+"§cДвор кейсов пока недоступен.");return;}
        int x=VillageLayout.ARRIVAL_X,z=VillageLayout.ARRIVAL_Z,y=HubLayout.FLOOR+1;
        if(!hub.loadChunk(x>>4,z>>4,false)||hub.getBlock(x,y-1,z).isAir()||
                !hub.getBlock(x,y,z).isAir()||!hub.getBlock(x,y+1,z).isAir()||
                CaseKioskLayout.zoneAt(x+.5,y,z+.5)!=null){
            p.sendMessage(PREFIX+"§cТочка прибытия закрыта.");return;
        }
        if(p.teleport(new Location(x+.5,y,z+.5,-90,0,hub),PlayerTeleportEvent.TeleportCause.PLUGIN)){
            p.sendTitle("§l§6КЕЙСЫ NEXORA","§fПривилегии  §7• §eМонеты §7• §bNXCoins",10,50,10);
            p.sendMessage(PREFIX+"§eПодойди к цветному ковру или нажми кейс. Ключ списывается только после подтверждения.");
        }
    }
    private void enter(Player p){
        if(!ready||hub==null){p.sendMessage(PREFIX+"§cЦитадель ещё не готова.");return;}
        if(pvp.inCombat(p)){p.sendMessage(PREFIX+"§cНельзя уйти в хаб во время боя.");return;}
        if(p.teleport(destination(),PlayerTeleportEvent.TeleportCause.PLUGIN))
            p.sendMessage(PREFIX+"§dДобро пожаловать в цитадель! §7Кейсы: §e/casewarp §7или следуй золотым стрелкам.");
    }
    private void exit(Player p){
        if(pvp.inCombat(p)){p.sendMessage(PREFIX+"§cНельзя телепортироваться в бою.");return;}
        Level target=getServer().getDefaultLevel();
        if(target==null||target==hub){p.sendMessage(PREFIX+"§cМир грифа недоступен.");return;}
        if(p.teleport(target.getSafeSpawn(),PlayerTeleportEvent.TeleportCause.PLUGIN))
            p.sendMessage(PREFIX+"§aВы в мире грифа. §7Покиньте охраняемую зону для начала игры.");
    }
    private void startBuild(CommandSender sender){
        if(ready||building||Files.exists(worldPath)||getServer().getLevelByName(WORLD)!=null||
                getServer().isLevelGenerated(WORLD)){
            sender.sendMessage(PREFIX+"§cМир уже существует или создаётся. Перезапись запрещена.");
            return;
        }
        if(!getServer().getOnlinePlayers().isEmpty()){
            sender.sendMessage(PREFIX+"§cДля строительства сервер должен быть без игроков.");return;
        }
        try{
            blueprint=new HubLayout();
            if(!getServer().generateLevel(WORLD,202603L,cn.nukkit.level.generator.Void.class,new HashMap<>()))
                throw new IOException("World generator refused to create "+WORLD);
            hub=getServer().getLevelByName(WORLD);
            if(hub==null||hub==getServer().getDefaultLevel())throw new IOException("No independent hub level");
            configureWorld();
            building=true;progress=0;durableChunks.clear();
            sender.sendMessage(PREFIX+"Строится отдельный мир "+WORLD+" — "+TOTAL+" чанков. Старый мир нетронут.");
            getServer().getScheduler().scheduleDelayedTask(this,()->buildStep(sender),1);
        }catch(IOException|RuntimeException e){getLogger().error("Cannot begin hub construction",e);sender.sendMessage(PREFIX+"§cОшибка создания мира; существующий мир не менялся.");}
    }
    private void buildStep(CommandSender sender){
        try{
            // Small bounded work per server tick. No chunk outside our separate hub is written.
            for(int i=0;i<2&&progress<TOTAL;i++,progress++){
                int cx=LOW_CHUNK+progress/WIDTH,cz=LOW_CHUNK+progress%WIDTH;
                BaseFullChunk chunk=hub.getChunk(cx,cz,true);
                for(int lx=0;lx<16;lx++)for(int lz=0;lz<16;lz++){
                    int x=(cx<<4)+lx,z=(cz<<4)+lz;
                    chunk.setBiomeId(lx,lz,1);
                    for(int y=HubLayout.MIN_Y;y<=HubLayout.TOP;y++){
                        int block=blueprint.get(x,y,z);
                        if(block!=0)chunk.setBlock(lx,y,lz,block>>4,block&15);
                    }
                }
                chunk.setGenerated();chunk.setPopulated();chunk.recalculateHeightMap();
                chunk.populateSkyLight();chunk.populateBlockLight();chunk.setLightPopulated();chunk.setChanged();
                for(HubLayout.Sign sign:blueprint.signs())if((sign.x()>>4)==cx&&(sign.z()>>4)==cz)writeSign(sign);
                if(!(hub.getProvider() instanceof LevelDBProvider provider))throw new IOException("Unexpected hub world provider");
                durableChunks.add(provider.saveChunkFuture(cx,cz,chunk));
            }
            if(progress<TOTAL){getServer().getScheduler().scheduleDelayedTask(this,()->buildStep(sender),1);return;}
            validate();
            if(!hub.save(true))throw new IOException("Hub save failed");
            finishBuild(sender,CompletableFuture.allOf(durableChunks.toArray(new CompletableFuture<?>[0])));
        }catch(IOException|RuntimeException e){
            building=false;ready=false;
            getLogger().error("Hub build interrupted; existing levels untouched, incomplete hub not activated",e);
            sender.sendMessage(PREFIX+"§cСтроительство прервано. Не активировано. Незавершённый отдельный мир не перезаписывается.");
        }
    }
    private void finishBuild(CommandSender sender,CompletableFuture<Void> commits){
        if(!commits.isDone()){getServer().getScheduler().scheduleDelayedTask(this,()->finishBuild(sender,commits),5);return;}
        try{
            commits.join(); // poll first: never sleep or wait for disk on the server thread
            Files.writeString(worldPath.resolve(MARKER),"NEXORA hub layout v1\n",StandardOpenOption.CREATE_NEW);
            ready=true;building=false;durableChunks.clear();initializeCases();
            sender.sendMessage(PREFIX+"§aЦитадель готова! "+blueprint.blockCount()+" блоков, "+blueprint.signs().size()+" интерактивных вывесок. /nexhub для осмотра. Для переключения /spawn: nexhub activate CONFIRM.");
        }catch(IOException|RuntimeException e){
            building=false;ready=false;durableChunks.clear();getLogger().error("Hub durability validation failed",e);
            sender.sendMessage(PREFIX+"§cМир не активирован: ошибка записи. Незавершённый мир не перезаписывается.");
        }
    }
    private void writeSign(HubLayout.Sign sign) throws IOException{
        Vector3 position=new Vector3(sign.x(),sign.y(),sign.z());
        BlockEntity tile=BlockEntity.createBlockEntity(BlockEntity.SIGN,hub.getChunk(sign.x()>>4,sign.z()>>4),
                    BlockEntity.getDefaultCompound(position,BlockEntity.SIGN));
        if(!(tile instanceof BlockEntitySign s))throw new IOException("Cannot instantiate kiosk sign entity "+sign.title());
        s.setText("§l§5NEXORA",sign.title(),"§7Нажать", "/"+sign.command());
        s.setColor(true,DyeColor.WHITE.getSignColor());s.setGlowing(true,true);
    }
    private Path backupDir(){return getDataFolder().toPath().resolve("previous-spawn");}
    private void activate(CommandSender sender){
        if(!ready){sender.sendMessage(PREFIX+"§cСначала постройте и проверьте цитадель.");return;}
        if(!getServer().getOnlinePlayers().isEmpty()){sender.sendMessage(PREFIX+"§cПереключайте спавн без игроков.");return;}
        try{
            if(active()){sender.sendMessage(PREFIX+"§eХаб уже основной /spawn.");return;}
            Path backup=backupDir();Files.createDirectories(backup);
            // Never replace a previous unresolved backup.
            Path old=coreFolder.resolve("spawn.properties");
            Path saved=backup.resolve("spawn.properties"),absent=backup.resolve("absent");
            if(Files.exists(saved)||Files.exists(absent))throw new IOException("Previous spawn backup already exists; inspect before activation");
            if(Files.exists(old))Files.copy(old,saved); else Files.createFile(absent);
            spawnStorage.save(HUB_SPAWN);
            sender.sendMessage(PREFIX+"§a/spawn перенесён в цитадель; первый вход новичков также в хаб. Старый спавн сохранён. Основной мир не изменён.");
        }catch(IOException|RuntimeException e){getLogger().error("Hub activation failed",e);sender.sendMessage(PREFIX+"§cНе удалось безопасно переключить /spawn.");}
    }
    private void deactivate(CommandSender sender){
        if(!getServer().getOnlinePlayers().isEmpty()){sender.sendMessage(PREFIX+"§cПереключайте спавн без игроков.");return;}
        try{
            if(!spawnStorage.load().map(HUB_SPAWN::equals).orElse(false)){
                sender.sendMessage(PREFIX+"§cТекущий /spawn изменён. Автоматический откат запрещён.");return;
            }
            Path backup=backupDir(),saved=backup.resolve("spawn.properties"),absent=backup.resolve("absent");
            if(Files.exists(saved)&&!Files.exists(absent)){
                SpawnData original=new SpawnStorage(backup).load().orElseThrow();
                spawnStorage.save(original);Files.delete(saved);
            }else if(Files.exists(absent)&&!Files.exists(saved)){
                spawnStorage.clear();Files.delete(absent);
            }else throw new IOException("Previous spawn backup missing or ambiguous");
            sender.sendMessage(PREFIX+"§aПредыдущий /spawn восстановлен. Цитадель сохранена как отдельный мир.");
        }catch(IOException|RuntimeException e){getLogger().error("Hub deactivation failed",e);sender.sendMessage(PREFIX+"§cАвтоматический откат не выполнен.");}
    }
    @EventHandler public void join(PlayerJoinEvent e){
        Player p=e.getPlayer();
        if(p.hasPlayedBefore()||!active())return;
        getServer().getScheduler().scheduleDelayedTask(this,()->{if(p.isOnline()&&active())enter(p);},10);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void teleport(PlayerTeleportEvent e){
        if(wayfinding!=null&&managed(e.getFrom())&&!managed(e.getTo()))wayfinding.clear(e.getPlayer());
        if((managed(e.getFrom())||managed(e.getTo()))&&pvp.inCombat(e.getPlayer()))e.setCancelled(true);
        if(managed(e.getTo())&&(!ready||outside(e.getTo())||e.getCause()==PlayerTeleportEvent.TeleportCause.ENDER_PEARL||
                e.getCause()==PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT))e.setCancelled(true);
        if(managed(e.getFrom())&&(e.getCause()==PlayerTeleportEvent.TeleportCause.NETHER_PORTAL||
                e.getCause()==PlayerTeleportEvent.TeleportCause.END_PORTAL||
                e.getCause()==PlayerTeleportEvent.TeleportCause.END_GATEWAY))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void move(PlayerMoveEvent e){
        if(ready&&managed(e.getFrom())&&managed(e.getTo())&&outside(e.getTo())&&!e.getPlayer().isCreative()&&!e.getPlayer().isSpectator()){
            e.setCancelled(true);
            getServer().getScheduler().scheduleTask(this,()->{
                Player p=e.getPlayer();if(p.isOnline()&&managed(p))p.teleport(destination(),PlayerTeleportEvent.TeleportCause.PLUGIN);
            });
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e){
        Player p=e.getPlayer();if(!managed(p))return;
        Block block=e.getBlock();
        if(caseKiosks!=null&&(e.getAction()==PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK||e.getAction()==PlayerInteractEvent.Action.LEFT_CLICK_BLOCK)&&caseKiosks.tap(p,block)){
            e.setCancelled(true);return;
        }
        if(ready&&e.getAction()==PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK&&block.getId()==Block.SIGN_POST){
            for(HubLayout.Sign sign:blueprint.signs())if(block.getFloorX()==sign.x()&&block.getFloorY()==sign.y()&&block.getFloorZ()==sign.z()){
                e.setCancelled(true);
                if(pvp.inCombat(p)||p.distanceSquared(block)>49)return;
                long now=System.currentTimeMillis();UUID id=p.getUniqueId();
                if(now<clicks.getOrDefault(id,0L))return;
                clicks.put(id,now+700);
                getServer().getScheduler().scheduleTask(this,()->{
                    if(p.isOnline()&&managed(p)&&!pvp.inCombat(p))getServer().dispatchCommand(p,sign.command());
                });return;
            }
        }
        if(!p.hasPermission("nexora.hub.edit")&&e.getAction()!=PlayerInteractEvent.Action.RIGHT_CLICK_AIR)e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void damage(EntityDamageEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void breakBlock(BlockBreakEvent e){if(caseKiosks!=null&&caseKiosks.protectedBlock(e.getBlock())){e.setCancelled(true);caseKiosks.tap(e.getPlayer(),e.getBlock());return;}if(managed(e.getBlock())&&!e.getPlayer().hasPermission("nexora.hub.edit"))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void place(BlockPlaceEvent e){if(caseKiosks!=null&&caseKiosks.protectedBlock(e.getBlock())){e.setCancelled(true);return;}if(managed(e.getBlock())&&!e.getPlayer().hasPermission("nexora.hub.edit"))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void signChange(SignChangeEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void bucketFill(PlayerBucketFillEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void bucketEmpty(PlayerBucketEmptyEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void hunger(PlayerFoodLevelChangeEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void drop(PlayerDropItemEvent e){if(managed(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void portal(EntityPortalEnterEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void projectile(ProjectileLaunchEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void ignite(BlockIgniteEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void burn(BlockBurnEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void piston(BlockPistonEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void change(EntityBlockChangeEvent e){if(managed(e.getEntity()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void leaves(LeavesDecayEvent e){if(managed(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void explode(EntityExplodeEvent e){if(managed(e.getPosition()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void blockExplode(BlockExplodeEvent e){if(managed(e.getPosition()))e.setCancelled(true);}
    @EventHandler public void quit(PlayerQuitEvent e){clicks.remove(e.getPlayer().getUniqueId());if(wayfinding!=null)wayfinding.clear(e.getPlayer());}
}
