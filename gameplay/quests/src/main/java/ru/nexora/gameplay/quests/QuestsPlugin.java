package ru.nexora.gameplay.quests;

import cn.nukkit.Player;
import cn.nukkit.block.*;
import cn.nukkit.command.*;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.*;
import cn.nukkit.event.player.*;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import cn.nukkit.plugin.PluginBase;
import ru.nexora.gameplay.ui.ChestUI;
import ru.nexora.nukkit.NexoraPlugin;
import java.util.*;
import java.util.concurrent.*;
import static cn.nukkit.block.BlockID.*;
import static ru.nexora.gameplay.quests.QuestCatalog.*;
import static ru.nexora.gameplay.quests.QuestRepository.*;

public final class QuestsPlugin extends PluginBase implements Listener {
    private NexoraPlugin foundation;
    private ChestUI ui;
    private QuestRepository repository;
    private final List<Signal> pending=new ArrayList<>();
    private final Map<UUID,Long> requests=new HashMap<>();
    private final Set<UUID> busy=new HashSet<>();
    private Set<String> excluded=Set.of();
    private CompletableFuture<Void> writes=CompletableFuture.completedFuture(null);
    private long serial;
    private String pruneDay="";
    private volatile boolean active;
    private static final Set<Integer> ORES=Set.of(GOLD_ORE,IRON_ORE,COAL_ORE,LAPIS_ORE,DIAMOND_ORE,REDSTONE_ORE,GLOWING_REDSTONE_ORE,EMERALD_ORE,QUARTZ_ORE,NETHER_GOLD_ORE,COPPER_ORE,DEEPSLATE_LAPIS_ORE,DEEPSLATE_IRON_ORE,DEEPSLATE_GOLD_ORE,DEEPSLATE_REDSTONE_ORE,LIT_DEEPSLATE_REDSTONE_ORE,DEEPSLATE_DIAMOND_ORE,DEEPSLATE_COAL_ORE,DEEPSLATE_EMERALD_ORE,DEEPSLATE_COPPER_ORE);
    private static final Set<Integer> WOODS=Set.of(LOG,LOG2,STRIPPED_SPRUCE_LOG,STRIPPED_BIRCH_LOG,STRIPPED_JUNGLE_LOG,STRIPPED_ACACIA_LOG,STRIPPED_DARK_OAK_LOG,STRIPPED_OAK_LOG,MANGROVE_LOG,STRIPPED_MANGROVE_LOG,CHERRY_LOG,STRIPPED_CHERRY_LOG,PALE_OAK_LOG,STRIPPED_PALE_OAK_LOG);
    private static final Set<String> HOSTILE=Set.of("EntityZombie","EntityHusk","EntityDrowned","EntitySkeleton","EntityStray","EntityBogged","EntitySpider","EntityCaveSpider","EntityCreeper","EntityEnderman","EntityEndermite","EntityWitch","EntityBlaze","EntityGhast","EntityGuardian","EntityElderGuardian","EntitySilverfish","EntitySlime","EntityMagmaCube","EntityPhantom","EntityPiglinBrute","EntityPillager","EntityVindicator","EntityEvoker","EntityVex","EntityRavager","EntityWitherSkeleton","EntityZoglin","EntityHoglin","EntityShulker","EntityBreeze","EntityWarden","EntityWither","EntityEnderDragon");

    @Override public void onEnable(){
        foundation=(NexoraPlugin)getServer().getPluginManager().getPlugin("NEXORA");
        ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");
        saveDefaultConfig();
        excluded=new HashSet<>(getConfig().getStringList("excluded-worlds"));
        excluded.addAll(Set.of("nexora_dungeon","nexora_event_arena"));
        try{
            repository=new QuestRepository(foundation.gameplayDatabase());
            repository.initialize().get(15,TimeUnit.SECONDS);
            pruneDay=today();repository.prune(pruneDay).get(15,TimeUnit.SECONDS);
        }catch(Exception e){
            getLogger().error("Could not initialize quest storage",e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        active=true;
        getServer().getPluginManager().registerEvents(this,this);
        getServer().getScheduler().scheduleRepeatingTask(this,this::flush,20);
        getLogger().info("NEXORA Quests 0.3 ready: story + daily");
    }
    private boolean eligible(Player p){
        return active&&p.isOnline()&&p.isSurvival()&&!excluded.contains(p.getLevel().getFolderName());
    }
    private static Kind blockKind(Block b){
        return ORES.contains(b.getId())?Kind.ORE:WOODS.contains(b.getId())?Kind.WOOD:null;
    }
    private static boolean crop(Block b){
        return b.getDamage()==7&&(b instanceof BlockWheat||b instanceof BlockCarrot||b instanceof BlockPotato||b instanceof BlockBeetroot);
    }
    private static QuestRepository.Position pos(Position p){
        return new QuestRepository.Position(p.getLevel().getFolderName(),p.getFloorX(),p.getFloorY(),p.getFloorZ());
    }
    private void enqueue(Signal s){
        if(!active)return;
        pending.add(s);
        if(pending.size()>=256)flush();
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void place(BlockPlaceEvent e){
        // Track placements by any game mode/player so they cannot feed another player's goals.
        if(blockKind(e.getBlock())!=null&&!excluded.contains(e.getBlock().getLevel().getFolderName()))
            enqueue(new Placement(pos(e.getBlock())));
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void piston(BlockPistonEvent e){
        if(excluded.contains(e.getBlock().getLevel().getFolderName()))return;
        BlockFace direction=e.isExtending()?e.getDirection():e.getDirection().getOpposite();
        // Piston-moved ore/logs are treated as placed, preventing a moved silk-touch loop.
        for(Block b:e.getBlocks())if(blockKind(b)!=null)enqueue(new Placement(pos(b.getSide(direction))));
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void harvest(BlockBreakEvent e){
        Block b=e.getBlock();Player p=e.getPlayer();
        if(excluded.contains(b.getLevel().getFolderName()))return;
        boolean count=eligible(p)&&!e.getInstaBreak()&&!e.isFastBreak()&&e.getDrops().length>0;
        Kind kind=blockKind(b);
        if(kind!=null){
            enqueue(new Break(pos(b),count?p.getUniqueId():null,kind,today()));
        }else if(count&&crop(b))enqueue(new Progress(p.getUniqueId(),Kind.CROP,today()));
    }
    @EventHandler(priority=EventPriority.MONITOR)
    public void kill(EntityDeathEvent e){
        // No player kills or friendly mobs; the finishing blow must be from a survival player.
        if(!HOSTILE.contains(e.getEntity().getClass().getSimpleName()))return;
        if(e.getEntity().getLevel()==null||excluded.contains(e.getEntity().getLevel().getFolderName()))return;
        if(e.getEntity().getLastDamageCause() instanceof EntityDamageByEntityEvent d
            &&!d.isCancelled()&&d.getDamager() instanceof Player p&&eligible(p))
            enqueue(new Progress(p.getUniqueId(),Kind.MOB,today()));
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void fish(PlayerFishEvent e){
        if(eligible(e.getPlayer())&&e.getLoot()!=null&&!e.getLoot().isNull())enqueue(new Progress(e.getPlayer().getUniqueId(),Kind.FISH,today()));
    }

    private void flush(){
        if(repository==null)return;
        String day=today();
        if(!pending.isEmpty()){
            List<Signal> batch=List.copyOf(pending);pending.clear();
            // The common database executor preserves exact submission order with reads & claims.
            writes=repository.apply(batch);
            writes.exceptionally(e->{getLogger().error("Quest progress batch could not be saved",e);return null;});
        }
        if(!day.equals(pruneDay)){
            pruneDay=day;
            writes=repository.prune(day);
            writes.exceptionally(e->{getLogger().error("Quest daily cleanup failed",e);return null;});
        }
    }
    @Override public void onDisable(){
        if(active){
            flush();
            try{writes.get(10,TimeUnit.SECONDS);}catch(Exception e){getLogger().error("Quest progress could not finish saving",e);}
        }
        active=false;requests.clear();busy.clear();
    }
    @EventHandler public void quit(PlayerQuitEvent e){requests.remove(e.getPlayer().getUniqueId());busy.remove(e.getPlayer().getUniqueId());}

    private void main(Runnable action){
        if(active)try{getServer().getScheduler().scheduleTask(this,action);}catch(RuntimeException ignored){}
    }
    private void message(Player p,String text){p.sendMessage("§5§lNEXORA §r§8» §r"+text);}
    private static String progressBar(int current,int target){
        int filled=Math.clamp(current*10/target,0,10);
        return "§a"+"■".repeat(filled)+"§8"+"■".repeat(10-filled)+" §f"+current+"/"+target;
    }
    private static String state(Status s){
        return s.claimed()?"§a✓ Награда получена":!s.available()?"§7Сначала забери прежнюю награду":s.progress()>=s.quest().goal()?"§aНажми, чтобы получить награду":"§7Задание выполняется";
    }

    private void open(Player p,Track track,boolean chat){
        UUID id=p.getUniqueId();String day=today();long request=++serial;
        requests.put(id,request);flush();
        repository.read(id,track,day).whenComplete((list,error)->main(()->{
            if(!Objects.equals(requests.get(id),request))return;
            Player q=getServer().getPlayer(id).orElse(null);if(q==null)return;
            if(error!=null){getLogger().error("Quest progress read failed",error);message(q,"§cНе удалось загрузить задания.");return;}
            if(track==Track.DAILY&&!today().equals(day)){open(q,track,chat);return;}
            if(chat){
                message(q,track==Track.STORY?"§dПуть героя":"§dЕжедневные испытания §7(до 00:00 UTC)");
                for(Status s:list)q.sendMessage("§b"+s.quest().id()+" §f"+s.quest().title()+" §7"+s.progress()+"/"+s.quest().goal()+" §8| "+state(s));
                q.sendMessage("§7Забрать готовую награду: §f/quests claim <id>");return;
            }
            List<ChestUI.Button> buttons=new ArrayList<>();
            buttons.add(new ChestUI.Button(4,340,"§dПуть героя",r->open(r,Track.STORY,false),"§7Постоянные этапы, 8 глав"));
            buttons.add(new ChestUI.Button(6,347,"§bЕжедневные испытания",r->open(r,Track.DAILY,false),"§7Обновляются в 00:00 UTC"));
            int[] slots=track==Track.STORY?new int[]{11,13,15,20,22,24,29,31}:new int[]{11,13,15,20,24,31};
            for(int i=0;i<list.size();i++){
                Status s=list.get(i);Quest task=s.quest();
                String color=s.claimed()?"§a":!s.available()?"§7":"§d";
                buttons.add(new ChestUI.Button(slots[i],s.claimed()?388:!s.available()?339:task.icon(),color+task.title(),r->claim(r,task,day,true),
                        "§7"+task.task(),progressBar(s.progress(),task.goal()),task.reward(),state(s)));
            }
            long done=list.stream().filter(Status::claimed).count();
            buttons.add(new ChestUI.Button(40,339,"§fВыполнено §b"+done+"/"+list.size(),r->open(r,track,false),"§7Нажми для обновления"));
            buttons.add(new ChestUI.Button(45,262,"§7Главное меню",r->getServer().dispatchCommand(r,"menu")));
            ui.open(q,track==Track.STORY?"§5✦ NEXORA • ПУТЬ ГЕРОЯ":"§5✦ NEXORA • ЕЖЕДНЕВНЫЕ",buttons);
        }));
    }
    private void claim(Player p,Quest q,String day,boolean reopen){
        UUID id=p.getUniqueId();
        if(!busy.add(id))return;
        flush();
        repository.claim(id,q,day).whenComplete((result,error)->main(()->{
            busy.remove(id);Player current=getServer().getPlayer(id).orElse(null);if(current==null)return;
            if(error!=null){getLogger().error("Quest claim failed",error);message(current,"§cНаграда не выдана. Попробуй позже.");return;}
            switch(result){
                case ACCEPTED->{
                    foundation.refreshPlayerHud(current);
                    message(current,"§aЗадание выполнено: §f"+q.title()+" §8| "+q.reward());
                    current.sendTitle("§d§lЗАДАНИЕ ВЫПОЛНЕНО","§f"+q.title(),5,35,10);
                }
                case ALREADY_CLAIMED->message(current,"§eНаграда уже получена.");
                case NOT_READY->message(current,"§eЗадание ещё не выполнено.");
                case EXPIRED->message(current,"§eНачался новый день. Задания обновлены.");
                case LOCKED->message(current,"§eЗабери награду предыдущего этапа.");
            }
            if(reopen)open(current,q.track(),false);
        }));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игрокам.");return true;}
        if(!active)return true;
        if(args.length==0){open(p,Track.STORY,false);return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "story"->open(p,Track.STORY,false);
            case "daily"->open(p,Track.DAILY,false);
            case "list"->open(p,args.length==2&&args[1].equalsIgnoreCase("daily")?Track.DAILY:Track.STORY,true);
            case "claim"->{
                Quest q=args.length==2?byId(args[1].toLowerCase(Locale.ROOT)):null;
                if(q==null)message(p,"§7/quests list [daily] — список и ID заданий.");
                else claim(p,q,today(),false);
            }
            default->message(p,"§7/quests [story|daily|list|claim <id>]");
        }
        return true;
    }
}
